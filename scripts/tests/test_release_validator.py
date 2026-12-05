"""Regression tests for release acceptance, including false Java verdicts."""
from copy import deepcopy
import json
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import pikepdf

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from check_release_validator import (CONTROLS, CORRUPTIONS, check_control, check_corruption,
                                     check_independent_validator, compare_report, expected_report, observe)
from release_validator_fixtures import build_controls, build_corruptions, save


def java_report(expected):
    """Model the relevant Java JSON fields for a report-reading regression."""
    items = []
    for code, findings in expected['rules'].items():
        for finding in findings:
            details = {key: value for key, value in finding.items() if key != 'level'}
            if code == 'COLLECTION_CHILD_VALIDATION' and 'sha256' in details:
                details['result'] = java_report(expected['children'][details['file']])
            items.append(dict(code=code, level=finding['level'], details=details))
    return dict(summary=dict(status=expected['status'], verification_spec=expected['profile'],
                             fail=len(expected['failures']), pdfa_status='PASS'),
                pdfa=dict(status='PASS', compliant=True, ran=True, flavour='4f'), items=items)


class ReleaseValidatorTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        directory = TemporaryDirectory()
        cls.addClassCleanup(directory.cleanup)
        cls.fixtures = Path(directory.name)
        build_controls(cls.fixtures)
        build_corruptions(cls.fixtures)
        cls.observations = {case: observe((cls.fixtures / f'{case}.pdf').read_bytes(), case)
                            for case in (*CONTROLS, *CORRUPTIONS)}

    def test_six_profile_controls_and_expected_failure_reasons(self):
        self.assertEqual({profile for profile, _ in CONTROLS.values()}, {'s', 'si', 'm', 'mi', 'c', 'ci'})
        for case, (profile, numbers) in CONTROLS.items():
            with self.subTest(case=case):
                check_control(self.observations[case], profile, numbers, self.observations, case)
                expected = expected_report(self.observations[case])
                self.assertEqual(expected['status'], 'PASS')
                compare_report(java_report(expected), expected, case)
        failures = {
            's-invalid-declaration': ['EAPDF_CONFORMANCE_VALUE'],
            's-missing-source-association': ['AF_RULE', 'ASSET_MATCH', 'SOURCE_AF'],
            'm-missing-name-tree-entry': ['AF_IN_NAME_TREE'],
            'ci-missing-member': ['COLLECTION_CHILD_VALIDATION'],
            'ci-wrong-type-child': ['COLLECTION_CHILD_VALIDATION', 'COLLECTION_CONTENT_TYPES'],
            'ci-invalid-child': ['COLLECTION_CHILD_VALIDATION'],
        }
        self.assertEqual(failures.keys(), CORRUPTIONS.keys())
        for case, codes in failures.items():
            with self.subTest(case=case):
                actual = self.observations[case]
                check_corruption(case, actual, self.observations[CORRUPTIONS[case]])
                expected = expected_report(actual)
                self.assertEqual(expected['failures'], codes)
                compare_report(java_report(expected), expected, case)

    def test_unmodified_collection_cannot_act_as_a_corruption(self):
        control = self.observations['ci']
        with self.assertRaisesRegex(ValueError, 'fixture bytes were unchanged'):
            check_corruption('ci-missing-member', control, control)

    def test_name_tree_requires_same_file_spec_object(self):
        with TemporaryDirectory() as directory, pikepdf.open(self.fixtures / 's-1.pdf') as doc:
            tree = pikepdf.NameTree(doc.Root.Names.EmbeddedFiles)
            tree['source-1.eml'] = doc.make_indirect(pikepdf.Dictionary(doc.Root.AF[0]))
            mutated = Path(directory) / 'different-file-spec.pdf'
            save(doc, mutated)
            with self.assertRaisesRegex(ValueError, 'different objects'):
                observe(mutated.read_bytes(), mutated.name)

    def test_nested_failure_must_have_expected_rule_and_payload_hash(self):
        case = 'ci-invalid-child'
        expected = expected_report(self.observations[case])
        correct = java_report(expected)
        for field, message in [('sha256', 'COLLECTION_CHILD_VALIDATION'), ('result', 'expected failures')]:
            with self.subTest(field=field):
                report = deepcopy(correct)
                child = next(row['details'] for row in report['items']
                             if row['code'] == 'COLLECTION_CHILD_VALIDATION' and row['level'] == 'FAIL')
                if field == 'sha256':
                    child[field] = '0' * 64
                else:
                    finding = next(row for row in child[field]['items'] if row['level'] == 'FAIL')
                    finding['code'] = 'UNRELATED_FAILURE'
                with self.assertRaisesRegex(ValueError, message):
                    compare_report(report, expected, case)

    def test_wrong_verdict_or_missing_required_finding_is_rejected(self):
        expected = expected_report(self.observations['s-1'])
        report = java_report(expected)
        report['summary']['status'] = 'FAIL'
        with self.assertRaisesRegex(ValueError, 'expected 1s PASS'):
            compare_report(report, expected, 's-1')

        for replacement in (None, 'N/A'):
            with self.subTest(replacement=replacement):
                report = java_report(expected)
                rows = report['items']
                finding = next(row for row in rows if row['code'] == 'EAPDF_CONFORMANCE_VALUE')
                if replacement is None:
                    rows.remove(finding)
                else:
                    finding['level'] = replacement
                with self.assertRaisesRegex(ValueError, 'EAPDF_CONFORMANCE_VALUE'):
                    compare_report(report, expected, 's-1')

    def test_completed_gate_rejects_wrong_java_result_with_right_overall_verdict(self):
        wrong_case = 'm-missing-name-tree-entry'

        def validate(jar, pdf, directory, status):
            report = java_report(expected_report(self.observations[pdf.stem]))
            report['summary'].update(file=str(pdf), run_state='COMPLETE', run_id='test')
            if pdf.stem == wrong_case:
                # FAIL for the intended rule, but attached to the healthy file.
                for row in report['items']:
                    if row['code'] == 'AF_IN_NAME_TREE' and row['level'] == 'FAIL':
                        row['details']['file'] = 'source-2.eml'
            (directory / f'{pdf.stem}.json').write_text(json.dumps(report))
            return report

        with TemporaryDirectory() as directory:
            path = Path(directory)
            jar = path / 'fake-validator.jar'
            jar.write_bytes(b'test-only validator candidate')
            evidence = path / 'evidence'
            with self.assertRaisesRegex(ValueError, f'{wrong_case}: AF_IN_NAME_TREE'):
                check_independent_validator(jar, evidence, validate, 'a' * 40)
            comparison = json.loads((evidence / 'comparison.json').read_text())
            self.assertEqual(comparison['status'], 'FAIL')
            self.assertEqual(comparison['cases'][wrong_case]['status'], 'FAIL')
            self.assertEqual(comparison['cases']['s-1']['status'], 'PASS')

    def test_gate_fails_for_missing_fixture_or_report(self):
        with TemporaryDirectory() as directory:
            path = Path(directory)
            jar = path / 'fake-validator.jar'
            jar.write_bytes(b'test-only validator candidate')
            with patch('check_release_validator.build_corruptions', return_value=None):
                with self.assertRaises(FileNotFoundError):
                    check_independent_validator(jar, path / 'no-fixture', self.fail, 'a' * 40)

            def missing_report(jar, pdf, directory, status):
                return java_report(expected_report(self.observations[pdf.stem]))

            with self.assertRaises(FileNotFoundError):
                check_independent_validator(jar, path / 'no-report', missing_report, 'a' * 40)


if __name__ == '__main__':
    unittest.main()
