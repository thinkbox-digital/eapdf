"""Check the README-only detector against real Git histories."""
import json
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest


DETECTOR = Path(__file__).resolve().parents[1] / 'scripts/is_readme_only.py'


def push(before, after, *, forced=False):
    return {'before': before, 'after': after, 'forced': forced}


def pull_request(base, head):
    return {'pull_request': {'base': {'sha': base}, 'head': {'sha': head}}}


class ReadmeOnlyTests(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory(prefix='eapdf-readme-only-')
        self.addCleanup(temporary.cleanup)
        self.directory = Path(temporary.name)
        self.repository = self.directory / 'repo'
        self.repository.mkdir()
        self.git('init', '--initial-branch=main')
        self.git('config', 'core.hooksPath', str(self.directory / 'no-hooks'))
        self.git('config', 'commit.gpgsign', 'false')
        self.git('config', 'user.email', 'eapdf-tests@example.test')
        self.git('config', 'user.name', 'EA-PDF tests')
        (self.repository / 'docs').mkdir()
        self.write('README.md', 'Root README')
        self.write('docs/README.md', 'Nested README')
        self.write('Convert.java', 'class Convert {}')
        self.base = self.commit('Initial tree')

    def git(self, *args):
        return subprocess.run(
            ['git', *args], cwd=self.repository, check=True, text=True, capture_output=True
        ).stdout.strip()

    def write(self, path, content):
        (self.repository / path).write_text(content + '\n', encoding='utf-8')

    def commit(self, message):
        self.git('add', '--all')
        self.git('commit', '--allow-empty', '-m', message)
        return self.git('rev-parse', 'HEAD')

    def edit_readme(self):
        self.write('README.md', 'Updated root README')
        return self.commit('Edit root README')

    def verify(self, result, event_name, event=None, *, invalid_json=False, repository=None):
        event_file = self.directory / 'event.json'
        if invalid_json:
            event_file.write_text('{', encoding='utf-8')
        else:
            event_file.write_text(json.dumps(event), encoding='utf-8')
        run = subprocess.run(
            [sys.executable, '-B', str(DETECTOR), event_name, str(event_file)],
            cwd=repository or self.repository, text=True, capture_output=True, timeout=10,
        )
        self.assertEqual(run.returncode, 0, run.stderr)
        self.assertEqual(run.stdout, f'{result}\n')

    def test_push_accepts_root_readme_edit(self):
        self.verify('true', 'push', push(self.base, self.edit_readme()))

    def test_push_compares_all_commits(self):
        self.write('Convert.java', 'class Convert { int status; }')
        self.commit('Change code first')
        self.verify('false', 'push', push(self.base, self.edit_readme()))

    def test_nested_readme_is_ineligible(self):
        self.write('docs/README.md', 'Updated nested README')
        self.verify('false', 'push', push(self.base, self.commit('Edit nested README')))

    def test_rename_to_root_readme_is_ineligible(self):
        self.git('rm', 'README.md')
        without_root = self.commit('Remove root README')
        self.git('mv', 'docs/README.md', 'README.md')
        self.verify('false', 'push', push(without_root, self.commit('Rename nested README')))

    def test_empty_diff_is_ineligible(self):
        self.verify('false', 'push', push(self.base, self.commit('Empty change')))

    def test_forced_or_non_fast_forward_push_runs_full_checks(self):
        old_head = self.commit('Old branch tip with the unchanged tree')
        self.git('switch', '-c', 'diverged', self.base)
        head = self.edit_readme()
        self.verify('false', 'push', push(self.base, head, forced=True))
        self.verify('false', 'push', push(old_head, head))

    def test_pull_request_uses_merge_base(self):
        self.write('Convert.java', 'class Convert { int targetBranchOnly; }')
        target = self.commit('Advance main independently')
        self.git('switch', '-c', 'readme-update', self.base)
        self.verify('true', 'pull_request', pull_request(target, self.edit_readme()))

    def test_pull_request_checks_earlier_code_changes(self):
        self.git('switch', '-c', 'feature', self.base)
        self.write('Convert.java', 'class Convert { int featureBranchChange; }')
        self.commit('Change code')
        self.verify('false', 'pull_request', pull_request(self.base, self.edit_readme()))

    def test_pull_request_with_ambiguous_merge_base_runs_full_checks(self):
        initial_tree = self.git('rev-parse', f'{self.base}^{{tree}}')
        left = self.git('commit-tree', initial_tree, '-p', self.base, '-m', 'Left base')
        right = self.git('commit-tree', initial_tree, '-p', self.base, '-m', 'Right base')
        target = self.git('commit-tree', initial_tree, '-p', left, '-p', right, '-m', 'Target merge')
        edited_tree = self.git('rev-parse', f'{self.edit_readme()}^{{tree}}')
        head = self.git('commit-tree', edited_tree, '-p', right, '-p', left, '-m', 'Head merge')
        self.assertEqual(set(self.git('merge-base', '--all', target, head).splitlines()), {left, right})
        self.verify('false', 'pull_request', pull_request(target, head))

    def test_missing_invalid_or_unsupported_event_runs_full_checks(self):
        head = self.edit_readme()
        for event_name, event in [
            ('workflow_dispatch', push(self.base, head)),
            ('workflow_call', push(self.base, head)),
            ('push', {'before': self.base, 'after': head}),
            ('push', push('0' * 40, head)),
            ('push', push('f' * 40, head)),
            ('push', push(self.base, 'f' * 40)),
            ('pull_request', pull_request('f' * 40, head)),
        ]:
            with self.subTest(event_name=event_name, event=event):
                self.verify('false', event_name, event)
        self.verify('false', 'push', invalid_json=True)

    def test_failed_tree_diff_runs_full_checks(self):
        head = self.edit_readme()
        tree = self.git('rev-parse', f'{head}^{{tree}}')
        (self.repository / '.git/objects' / tree[:2] / tree[2:]).unlink()
        self.verify('false', 'push', push(self.base, head))

    def test_shallow_history_runs_full_checks(self):
        head = self.edit_readme()
        clone = self.directory / 'shallow'
        self.git('clone', '--depth=2', self.repository.as_uri(), str(clone))
        self.verify('false', 'push', push(self.base, head), repository=clone)


if __name__ == '__main__':
    unittest.main()
