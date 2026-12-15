"""Identify a GitHub push or pull request that only edits the root README."""
import json
from pathlib import Path
import re
import subprocess
import sys


COMMIT_ID = re.compile(r'(?:[0-9a-f]{40}|[0-9a-f]{64})')


def git(*args):
    return subprocess.check_output(
        ['git', '--no-replace-objects', *args], stderr=subprocess.DEVNULL
    )


def verify_commit(value):
    if not isinstance(value, str) or not COMMIT_ID.fullmatch(value):
        raise ValueError('Missing or invalid commit ID')
    actual = git('rev-parse', '--verify', f'{value}^{{commit}}').strip()
    if actual != value.encode('ascii'):
        raise ValueError('The event must identify a commit directly')
    return value


def is_readme_only(event_name, event):
    if event_name not in ('push', 'pull_request'):
        return False
    if git('rev-parse', '--is-shallow-repository').strip() != b'false':
        return False

    if event_name == 'push':
        if event['forced'] is not False:
            return False
        base = verify_commit(event['before'])
        head = verify_commit(event['after'])
        git('merge-base', '--is-ancestor', base, head)
    else:
        pull_request = event['pull_request']
        target = verify_commit(pull_request['base']['sha'])
        head = verify_commit(pull_request['head']['sha'])
        bases = git('merge-base', '--all', target, head).splitlines()
        if len(bases) != 1:
            return False
        base = bases[0].decode('ascii')

    changes = git(
        'diff', '--no-ext-diff', '--no-renames', '--ignore-submodules=none',
        '--name-status', '-z', base, head, '--'
    )
    return changes == b'M\0README.md\0'


def main():
    try:
        event_name, event_path = sys.argv[1:]
        event = json.loads(Path(event_path).read_text(encoding='utf-8'))
        readme_only = is_readme_only(event_name, event)
    except (KeyError, OSError, subprocess.SubprocessError, TypeError, ValueError):
        # Unavailable event data or history means the full checks must run.
        readme_only = False

    print('true' if readme_only else 'false')


if __name__ == '__main__':
    main()
