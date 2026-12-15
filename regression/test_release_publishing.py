"""Exercise the Bash publisher against an isolated GitHub CLI and release store."""
import fnmatch
import hashlib
import json
import os
from pathlib import Path
import shlex
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest


ROOT = Path(__file__).resolve().parents[1]
PUBLISHER = ROOT / 'scripts/publish_release_packages.sh'
REPOSITORY = 'example/viewer'
TAG = 'v2.8.0-beta.2'
PREVIOUS_TAG = 'v2.8.0-beta.1'
COMMIT = '1234567890abcdef1234567890abcdef12345678'
JAR = 'emailtopdfa-2.8.0-beta.2.jar'
LICENSES = 'licenses-and-notices-2.8.0-beta.2.zip'
MANIFEST = 'SHA256SUMS'


def checksum(content):
    return hashlib.sha256(content.encode('utf-8')).hexdigest()


def manifest(assets):
    return ''.join(f'{checksum(content)}  {name}\n' for name, content in sorted(assets.items()))


class ReleasePublishingTests(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory(prefix='eapdf-release-publishing-test-')
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.candidates = self.root / 'release-candidates'
        self.candidates.mkdir()
        notes = self.root / 'notes'
        notes.mkdir()
        (notes / 'release-notes.md').write_text('Verified release notes\n', encoding='utf-8')
        self.assets = {JAR: 'verified creator package\n', LICENSES: 'verified licenses archive\n'}
        self.assets[MANIFEST] = manifest(self.assets)
        for name, content in self.assets.items():
            (self.candidates / name).write_text(content, encoding='utf-8')
        binary = self.root / 'bin'
        binary.mkdir()
        fake = binary / 'gh'
        executable = shlex.quote(sys.executable)
        test_file = shlex.quote(str(Path(__file__).resolve()))
        fake.write_text(f'#!/bin/sh\nexec {executable} {test_file} --fake-gh "$@"\n', encoding='utf-8')
        fake.chmod(0o755)
        self.state = self.root / 'releases.json'
        self.environment = dict(os.environ, GITHUB_REPOSITORY=REPOSITORY, RELEASE_TAG=TAG,
                                VERIFIED_COMMIT=COMMIT, VERIFIED_MANIFEST=checksum(self.assets[MANIFEST]),
                                RUNNER_TEMP=str(self.root), FAKE_GH_STATE=str(self.state),
                                PATH=os.pathsep.join((str(binary), os.environ['PATH'])))

    def run_publisher(self, proposed_assets, *, draft=True, corrupt_download=False):
        previous = release(100, PREVIOUS_TAG, False, {'prior.jar': 'published prior bytes'})
        releases = [previous]
        if proposed_assets is not None:
            releases.append(release(200, TAG, draft, proposed_assets))
        write_state(self.state, {'releases': releases, 'events': [],
                                 'corrupt_download': corrupt_download})
        process = subprocess.run(['bash', str(PUBLISHER)], cwd=self.candidates, env=self.environment,
                                 text=True, capture_output=True, timeout=25)
        return process, read_state(self.state)

    def changed(self):
        old_assets = {JAR: self.assets[JAR], LICENSES: 'different archive from an earlier run\n'}
        old_assets[MANIFEST] = manifest(old_assets)
        return old_assets

    def assert_published(self, process, state, uploads, *, created=False):
        self.assertEqual(process.returncode, 0, process.stdout + process.stderr)
        self.assertEqual(state['releases'], [release(200, TAG, False, self.assets)])
        events = [event for event in state['events'] if event[0] != 'download']
        expected_events = [['create', 200]] if created else []
        expected_events.extend(['upload', 200, name] for name in uploads)
        self.assertEqual(events, expected_events + [['publish', 200], ['delete', 100]])
        publish_at = state['events'].index(['publish', 200])
        self.assertEqual(state['events'][publish_at - 1], ['download', 200])

    def test_new_draft_uploads_the_manifest_last(self):
        process, state = self.run_publisher(None)
        self.assert_published(process, state, [JAR, LICENSES, MANIFEST], created=True)

    def test_stale_draft_replaces_changed_asset_and_manifest_only(self):
        process, state = self.run_publisher(self.changed())
        self.assert_published(process, state, [LICENSES, MANIFEST])

    def test_public_mismatch_preserves_both_releases_and_assets(self):
        old_assets = self.changed()
        process, state = self.run_publisher(old_assets, draft=False)
        self.assertNotEqual(process.returncode, 0, process.stdout + process.stderr)
        self.assertEqual(state['releases'], [
            release(100, PREVIOUS_TAG, False, {'prior.jar': 'published prior bytes'}),
            release(200, TAG, False, old_assets),
        ])
        self.assertTrue(all(event[0] == 'download' for event in state['events']), state['events'])

    def test_partial_draft_backfills_missing_assets(self):
        process, state = self.run_publisher({LICENSES: self.assets[LICENSES]})
        self.assert_published(process, state, [JAR, MANIFEST])

    def test_failed_download_verification_leaves_draft_and_previous_release_in_place(self):
        process, state = self.run_publisher(self.changed(), corrupt_download=True)
        self.assertNotEqual(process.returncode, 0, process.stdout + process.stderr)
        self.assertEqual(state['releases'], [
            release(100, PREVIOUS_TAG, False, {'prior.jar': 'published prior bytes'}),
            release(200, TAG, True, self.assets),
        ])
        self.assertIn(['upload', 200, LICENSES], state['events'])
        self.assertEqual(state['events'][-1], ['download', 200])
        self.assertTrue(all(event[0] in ('upload', 'download') for event in state['events']))

    def test_unexpected_draft_asset_prevents_repair_and_cleanup(self):
        unrecognized = {**self.changed(), 'manual-extra.txt': 'keep this asset'}
        process, state = self.run_publisher(unrecognized)
        self.assertNotEqual(process.returncode, 0, process.stdout + process.stderr)
        self.assertEqual(state['releases'], [
            release(100, PREVIOUS_TAG, False, {'prior.jar': 'published prior bytes'}),
            release(200, TAG, True, unrecognized),
        ])
        self.assertEqual(state['events'], [])


def release(identifier, tag, draft, assets):
    return {'id': identifier, 'tag_name': tag, 'draft': draft,
            'prerelease': '-beta.' in tag, 'immutable': False, 'assets': dict(assets)}


def read_state(path):
    return json.loads(path.read_text(encoding='utf-8'))


def write_state(path, state):
    path.write_text(json.dumps(state), encoding='utf-8')


def metadata(item):
    assets = [{'name': name, 'digest': 'sha256:' + checksum(content), 'state': 'uploaded',
               'size': len(content.encode('utf-8'))}
              for name, content in sorted(item['assets'].items())]
    return dict(item, assets=assets, html_url=f'https://github.com/{REPOSITORY}/releases/tag/{item["tag_name"]}')


def cli_arguments(arguments):
    options, positional = {}, []
    arguments = iter(arguments)
    for argument in arguments:
        if argument == '--':
            positional.extend(arguments)
        elif argument in ('--repo', '--dir', '-D', '--pattern', '-p', '--jq', '-q', '--json',
                          '--method', '-X', '--title', '--notes-file', '-f', '--raw-field', '-F', '--field'):
            options.setdefault(argument, []).append(next(arguments))
        elif argument.startswith('--') and '=' in argument:
            option, value = argument.split('=', 1)
            options.setdefault(option, []).append(value)
        elif argument.startswith('-'):
            options[argument] = [True]
        else:
            positional.append(argument)
    return options, positional


def fake_gh(arguments):
    state_path = Path(os.environ['FAKE_GH_STATE'])
    state = read_state(state_path)
    releases = state['releases']
    events = state['events']
    family, *rest = arguments
    result = None
    if family == 'api':
        options, [endpoint] = cli_arguments(rest)
        method = options.get('--method', options.get('-X', ['GET']))[0]
        prefix = f'repos/{REPOSITORY}/'
        assert endpoint.startswith(prefix), endpoint
        endpoint = endpoint.removeprefix(prefix)
        if endpoint == f'commits/refs/tags/{TAG}':
            result = {'sha': COMMIT}
        elif endpoint.split('?', 1)[0] == 'releases':
            result = [metadata(item) for item in releases]
        else:
            collection, identifier = endpoint.split('/')
            assert collection == 'releases' and identifier.isdigit(), endpoint
            item = next(item for item in releases if item['id'] == int(identifier))
            if method == 'GET':
                result = metadata(item)
            elif method == 'PATCH':
                events.append(['publish', item['id']])
                write_state(state_path, state)
                fields = sum((options.get(flag, []) for flag in ('-F', '--field', '-f', '--raw-field')), [])
                assert item['draft'] and item['tag_name'] == TAG and 'draft=false' in fields, fields
                body = next(field.removeprefix('body=@') for field in fields if field.startswith('body=@'))
                assert Path(body).read_text(encoding='utf-8') == 'Verified release notes\n'
                item['draft'] = False
                item['prerelease'] = 'prerelease=true' in fields
                result = metadata(item)
            elif method == 'DELETE':
                events.append(['delete', item['id']])
                write_state(state_path, state)
                assert not item['immutable'] and item['tag_name'] == PREVIOUS_TAG
                assert any(candidate['tag_name'] == TAG and not candidate['draft'] for candidate in releases)
                releases.remove(item)
            else:
                raise AssertionError(f'Unexpected HTTP method {method}')
    elif family == 'release':
        action, *rest = rest
        options, [tag, *files] = cli_arguments(rest)
        assert tag == TAG, tag
        if action == 'create':
            assert '--draft' in options and '--verify-tag' in options
            assert all(item['tag_name'] != tag for item in releases)
            item = release(200, tag, True, {})
            releases.append(item)
            events.append(['create', item['id']])
        else:
            item = next(item for item in releases if item['tag_name'] == tag)
        if action in ('create', 'upload'):
            for argument in files:
                path = Path(argument)
                events.append(['upload', item['id'], path.name])
                write_state(state_path, state)
                assert item['draft'], 'A public release cannot be modified'
                assert path.name not in item['assets'] or '--clobber' in options, path.name
                item['assets'][path.name] = path.read_text(encoding='utf-8')
        elif action == 'download':
            events.append(['download', item['id']])
            directory = Path(options.get('--dir', options.get('-D', []))[0])
            patterns = options.get('--pattern', options.get('-p', ['*']))
            corrupt = state['corrupt_download'] and any(event[0] == 'upload' for event in events)
            directory.mkdir(parents=True, exist_ok=True)
            for name, content in item['assets'].items():
                if any(fnmatch.fnmatchcase(name, pattern) for pattern in patterns):
                    if corrupt and name == LICENSES:
                        content = 'corrupted on download\n'
                    (directory / name).write_text(content, encoding='utf-8')
        elif action == 'view':
            result = {'databaseId': item['id'], 'isDraft': item['draft'], 'isPrerelease': item['prerelease'],
                      'tagName': item['tag_name'], 'assets': metadata(item)['assets']}
        else:
            raise AssertionError(f'Unexpected release command {action}')
    else:
        raise AssertionError(f'Unexpected gh command {arguments!r}')
    write_state(state_path, state)
    if result is None:
        return
    output = json.dumps(result)
    query = options.get('--jq', options.get('-q', []))
    if query:
        subprocess.run(['jq', '-r', query[0]], input=output, text=True, check=True)
    else:
        print(output)


if __name__ == '__main__':
    if sys.argv[1:2] == ['--fake-gh']:
        fake_gh(sys.argv[2:])
    else:
        unittest.main()
