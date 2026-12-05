"""Compare the packaged Java validator with a bounded, independent fixture oracle."""

from collections import Counter
from copy import deepcopy
import hashlib
from io import BytesIO
import json
import re
from xml.etree import ElementTree as ET

import pikepdf

from release_validator_fixtures import build_controls, build_corruptions

ID = '{http://www.pdfa.org/eapdf/ns/id/}'
MAIL = '{http://www.pdfa.org/eapdf/ns/meta/}'
RDF = '{http://www.w3.org/1999/02/22-rdf-syntax-ns#}'
PROFILES = {'s', 'si', 'm', 'mi', 'c', 'ci'}
GUIDS = {n: f'uuid:00000000-0000-4000-8000-{n:012d}' for n in (1, 2)}
CONTROLS = {
    's-1': ('s', (1,)), 's-2': ('s', (2,)), 'si-1': ('si', (1,)), 'si-2': ('si', (2,)),
    'm': ('m', (1, 2)), 'mi': ('mi', (1, 2)), 'c': ('c', (1, 2)), 'ci': ('ci', (1, 2)),
}
CORRUPTIONS = {
    's-invalid-declaration': 's-1', 's-missing-source-association': 's-1',
    'm-missing-name-tree-entry': 'm', 'ci-missing-member': 'ci',
    'ci-wrong-type-child': 'ci', 'ci-invalid-child': 'ci',
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def write_json(path, value):
    path.write_text(json.dumps(value, indent=2, sort_keys=True) + '\n', encoding='utf-8')


def observe(data, location):
    """Read back saved bytes with libqpdf. Keep the PDF object links and child identity observable."""
    with pikepdf.Pdf.open(BytesIO(data), attempt_recovery=False) as pdf:
        warnings = pdf.check_pdf_syntax()
        require(not warnings, f'{location}: libqpdf object check found {warnings}')
        root = pdf.Root
        xml = ET.fromstring(root.Metadata.read_bytes())
        identification = {}
        for field in ('version', 'rev', 'conformance'):
            nodes = xml.findall(f'.//{ID}{field}')
            require(len(nodes) == 1, f'{location}: expected one {field} declaration')
            node = nodes[0]
            require(not len(node), f'{location}: unexpected compound {field} declaration')
            if node.attrib:
                require(set(node.attrib) == {RDF + 'resource'} and not node.text,
                        f'{location}: unexpected attributes on {field}')
                identification[field] = ['resource', node.attrib[RDF + 'resource']]
            else:
                identification[field] = ['text', node.text]
        tree = dict(pikepdf.NameTree(root.Names.EmbeddedFiles).items())
        associations = {}
        for spec in root.get('/AF', []):
            name = str(spec.UF)
            require(spec.is_indirect and name not in associations, f'{location}: ambiguous /AF file {name}')
            associations[name] = spec
        files = {}
        for name in sorted(tree.keys() | associations.keys()):
            spec = tree[name] if name in tree else associations[name]
            require(spec.is_indirect and spec.Type == '/Filespec' and str(spec.F) == str(spec.UF) == name,
                    f'{location}: unexpected file specification for {name}')
            if name in tree and name in associations:
                require(spec.objgen == associations[name].objgen,
                        f'{location}: /AF and name tree refer to different objects for {name}')
            stream = spec.EF.UF
            require(stream.is_indirect and spec.EF.F.objgen == stream.objgen and stream.Type == '/EmbeddedFile',
                    f'{location}: inconsistent embedded streams for {name}')
            payload = stream.read_bytes()
            require(stream.Params.Size == len(payload) and bytes(stream.Params.CheckSum) == hashlib.md5(payload).digest(),
                    f'{location}: size or checksum differs for {name}')
            entry = {'associated': name in associations, 'registered': name in tree,
                     'relationship': str(spec.AFRelationship), 'media_type': str(stream.Subtype),
                     'collection_item': '/CI' in spec, 'size': len(payload), 'sha256': digest(payload)}
            if '/CI' in spec:
                entry['child'] = observe(payload, f'{location}/{name}')
            files[name] = entry
        return {
            'sha256': digest(data), 'identification': identification,
            'collection': '/Collection' in root, 'show_title': root.ViewerPreferences.DisplayDocTitle is True,
            'mail_guids': sorted(e.text for e in xml.findall(f'.//{MAIL}email/{RDF}Bag/{RDF}li/{MAIL}Mail_GUID')),
            'files': files,
        }


def check_control(observation, profile, numbers, controls, label):
    require(observation['identification'] == {'version': ['text', '1'], 'rev': ['text', '2024'],
                                               'conformance': ['text', profile]},
            f'{label}: incorrect control declaration')
    collection = profile in ('c', 'ci')
    require(observation['collection'] == collection and observation['show_title'],
            f'{label}: incorrect control catalog')
    require(observation['mail_guids'] == [GUIDS[n] for n in numbers], f'{label}: wrong email GUID inventory')
    expected_files = {}
    if not profile.endswith('i'):
        expected_files.update({f'source-{n}.eml': ('/Source', '/message/rfc822', False) for n in numbers})
    if collection:
        expected_files.update({f'child-{n}.pdf': ('/Data', '/application/pdf', True) for n in numbers})
    require(observation['files'].keys() == expected_files.keys(), f'{label}: wrong control file inventory')
    for name, (relationship, media_type, child) in expected_files.items():
        entry = observation['files'][name]
        require(entry['associated'] and entry['registered'] and entry['relationship'] == relationship
                and entry['media_type'] == media_type and entry['collection_item'] == child,
                f'{label}: wrong file association or type for {name}')
        if child:
            number = int(name.removeprefix('child-').removesuffix('.pdf'))
            require(entry['child'] == controls[f's{profile[1:]}-{number}'],
                    f'{label}: {name} does not embed the expected standalone control')


def check_corruption(case, actual, control):
    """Require the intended delta from the corresponding clean control."""
    expected = deepcopy(control)
    require(actual['sha256'] != control['sha256'], f'{case}: fixture bytes were unchanged')
    expected['sha256'] = actual['sha256']
    if case == 's-invalid-declaration':
        expected['identification']['conformance'] = ['resource', 's']
    elif case == 's-missing-source-association':
        expected['files']['source-1.eml']['associated'] = False
    elif case == 'm-missing-name-tree-entry':
        expected['files']['source-1.eml']['registered'] = False
    elif case == 'ci-missing-member':
        del expected['files']['child-1.pdf']
    elif case in ('ci-wrong-type-child', 'ci-invalid-child'):
        old = expected['files']['child-1.pdf']
        new = actual['files']['child-1.pdf']
        require(old['sha256'] != new['sha256'], f'{case}: embedded child bytes were unchanged')
        old.update(sha256=new['sha256'], size=new['size'])
        old['child']['sha256'] = new['sha256']
        if case == 'ci-wrong-type-child':
            old['child']['identification']['version'] = ['text', '2']
        else:
            old['child']['show_title'] = False
    else:
        raise ValueError(f'Unknown corruption: {case}')
    require(actual == expected, f'{case}: independently observed object changes differ from the recipe')


def expected_report(observation):
    """Map the independent object findings to the Java report contract."""
    declaration = observation['identification']
    profile = declaration['conformance'][1]
    files = observation['files']
    rows = {}

    def add(code, level, **details):
        rows.setdefault(code, []).append(dict(level=level, **details))

    def check(code, passed, **details):
        add(code, 'PASS' if passed else 'FAIL', **details)

    check('EAPDF_VERSION', declaration['version'] == ['text', '1'])
    check('EAPDF_REV', declaration['rev'] == ['text', '2024'])
    check('EAPDF_CONFORMANCE_VALUE', declaration['conformance'][0] == 'text' and profile in PROFILES)
    check('DISPLAY_DOCTITLE', observation['show_title'])
    check('AF_RULE', profile.endswith('i') or any(f['associated'] for f in files.values()))
    sources = {name: f for name, f in files.items() if f['relationship'] == '/Source'}
    missing_source = False
    if profile.endswith('i'):
        add('SOURCE_AF', 'N/A')
    else:
        missing_source = not any(f['associated'] for f in sources.values())
        check('SOURCE_AF', not missing_source)
        if missing_source:
            for name in sources:
                check('ASSET_MATCH', False, file=name)
    for name, entry in files.items():
        if entry['associated']:
            check('AF_IN_NAME_TREE', entry['registered'], file=name)
    if 'AF_IN_NAME_TREE' not in rows:
        add('AF_IN_NAME_TREE', 'N/A')
    check('EMBEDDEDFILES_PRESENT', any(f['registered'] for f in files.values()) or profile.endswith('i'))
    children = {}
    if observation['collection']:
        represented = set()
        for name, entry in files.items():
            if entry['collection_item']:
                child = entry['child']
                child_expected = expected_report(child)
                children[name] = child_expected
                identity = child['identification']
                check('COLLECTION_CONTENT_TYPES', identity['version'] == ['text', '1']
                      and identity['rev'] == ['text', '2024']
                      and identity['conformance'][0] == 'text' and identity['conformance'][1] in PROFILES,
                      file=name)
                check('COLLECTION_CHILD_VALIDATION', child_expected['status'] == 'PASS',
                      file=name, sha256=entry['sha256'])
                represented.update(child['mail_guids'])
        check('COLLECTION_CHILD_VALIDATION', bool(children), count=len(children))
        missing = sorted(set(observation['mail_guids']) - represented)
        if missing:
            add('COLLECTION_CHILD_VALIDATION', 'FAIL', missing_mail_guids=missing)
    else:
        add('COLLECTION_CONTENT_TYPES', 'N/A')
        add('COLLECTION_CHILD_VALIDATION', 'N/A')
    if missing_source:
        # Removing the primary association also removes the source evidence for
        # these dependent comparisons. Require the specific diagnostics.
        add('VALIDATION_INCOMPLETE', 'WARN', rule='DPM_BODY_MEDIA_TYPE_MATCH_SOURCE')
        add('VALIDATION_INCOMPLETE', 'WARN', rule='ASSET_NUMBERMESSAGES_MATCH_RENDERED')
        add('VALIDATION_INCOMPLETE', 'WARN', rules=['ASSET_CONTENTTYPE_MATCH', 'ASSET_MD5_MATCH', 'ASSET_SIZE_MATCH'])
    else:
        add('VALIDATION_INCOMPLETE', 'N/A')
    failures = sorted(code for code, findings in rows.items() for row in findings if row['level'] == 'FAIL')
    return dict(profile='1' + profile, status='FAIL' if failures else 'PASS',
                rules=rows, failures=failures, children=children)


def compare_report(report, expected, label):
    summary = report['summary']
    require(summary['status'] == expected['status'] and summary['verification_spec'] == expected['profile'],
            f'{label}: expected {expected["profile"]} {expected["status"]}, got '
            f'{summary["verification_spec"]} {summary["status"]}')
    pdfa = report['pdfa']
    require(pdfa['status'] == 'PASS' and pdfa['ran'] is True and pdfa['compliant'] is True
            and pdfa['flavour'] == '4f' and summary['pdfa_status'] == 'PASS',
            f'{label}: PDF/A-4f did not pass')
    findings = report['items']
    failures = sorted(row['code'] for row in findings if row['level'] == 'FAIL')
    require(failures == expected['failures'] and summary['fail'] == len(failures),
            f'{label}: expected failures {expected["failures"]}, found {failures}')
    observed = {}
    child_reports = {}
    for row in findings:
        code = row['code']
        if code in expected['rules']:
            details = row.get('details') or {}
            fields = {key: details[key] for key in ('file', 'sha256', 'count', 'missing_mail_guids', 'rule', 'rules')
                      if key in details}
            if 'rules' in fields:
                fields['rules'] = sorted(fields['rules'])
            observed.setdefault(code, []).append(dict(level=row['level'], **fields))
            if code == 'COLLECTION_CHILD_VALIDATION' and 'result' in details:
                name = details['file']
                require(name not in child_reports, f'{label}: duplicate child report for {name}')
                child_reports[name] = details['result']
    for code, wanted in expected['rules'].items():
        actual = observed.get(code, [])
        require(Counter(map(json.dumps, actual)) == Counter(map(json.dumps, wanted)),
                f'{label}: {code}: expected {wanted}, found {actual}')
    require(child_reports.keys() == expected['children'].keys(), f'{label}: incorrect set of recursive reports')
    children = {name: compare_report(child_reports[name], child, f'{label}/{name}')
                for name, child in expected['children'].items()}
    return dict(profile=summary['verification_spec'], status=summary['status'], pdfa=pdfa['status'],
                failures=failures, rules=observed, children=children)


def check_independent_validator(jar, directory, validate, commit):
    directory.mkdir()
    require(re.fullmatch(r'[0-9a-f]{40}', commit), 'Expected the checked-out release commit')
    validator_hash = digest(jar.read_bytes())
    evidence = dict(status='FAIL', commit=commit, validator=dict(file=jar.name, sha256=validator_hash),
                    tools=dict(pikepdf=pikepdf.__version__, libqpdf=pikepdf.__libqpdf_version__), cases={})
    try:
        build_controls(directory)
        build_corruptions(directory)
        observations = {}
        for case in (*CONTROLS, *CORRUPTIONS):
            observation = observe((directory / f'{case}.pdf').read_bytes(), case)
            observations[case] = observation
            entry = evidence['cases'][case] = dict(observation=observation, status='FAIL')
            if case in CONTROLS:
                check_control(observation, *CONTROLS[case], observations, case)
            else:
                check_corruption(case, observation, observations[CORRUPTIONS[case]])
            entry['expected'] = expected_report(observation)
            require(entry['expected']['status'] == ('PASS' if case in CONTROLS else 'FAIL'),
                    f'{case}: fixture did not establish the required verdict')
            entry['status'] = 'PENDING'
        for case, entry in evidence['cases'].items():
            pdf = directory / f'{case}.pdf'
            entry['report'] = f'{case}.json'
            entry['status'] = 'FAIL'
            try:
                report = validate(jar, pdf, directory, entry['expected']['status'])
                entry['report_sha256'] = digest((directory / entry['report']).read_bytes())
                require(report['summary']['run_state'] == 'COMPLETE' and report['summary']['run_id']
                        and report['summary']['file'] == str(pdf), f'{case}: missing or mismatched completed report')
                entry['observed'] = compare_report(report, entry['expected'], case)
                require(digest(pdf.read_bytes()) == entry['observation']['sha256'],
                        f'{case}: fixture bytes changed after independent inspection')
                entry['status'] = 'PASS'
            except Exception as error:
                entry['error'] = str(error)
                raise
        require(digest(jar.read_bytes()) == validator_hash, 'Validator bytes changed during independent verification')
        evidence['status'] = 'PASS'
    except Exception as error:
        evidence['error'] = str(error)
        raise
    finally:
        write_json(directory / 'comparison.json', evidence)
