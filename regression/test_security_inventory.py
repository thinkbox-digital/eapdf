from pathlib import Path
import json
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile

from scripts.security_inventory import desktop_version, maven_components, pom_licenses, write_bom


class SecurityInventoryTests(unittest.TestCase):
    def test_pom_licenses_resolve_parents_in_an_isolated_repository(self):
        with TemporaryDirectory() as directory:
            repository = Path(directory)
            parent = repository / 'example' / 'parent' / '1' / 'parent-1.pom'
            child = repository / 'example' / 'nested' / 'child' / '1' / 'child-1.pom'
            parent.parent.mkdir(parents=True)
            child.parent.mkdir(parents=True)
            parent.write_text(
                '<project xmlns="http://maven.apache.org/POM/4.0.0">'
                '<licenses><license><name>Example License</name></license></licenses></project>'
            )
            child.write_text(
                '<project xmlns="http://maven.apache.org/POM/4.0.0">'
                '<parent><groupId>example</groupId><artifactId>parent</artifactId>'
                '<version>1</version></parent><groupId>example.nested</groupId></project>'
            )
            self.assertEqual([{'license': {'name': 'Example License'}}], pom_licenses(child))

    def test_desktop_sbom_uses_the_packaged_viewer_version(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            jar = root / 'viewer.jar'
            with ZipFile(jar, 'w') as package:
                package.writestr('eapdf/viewer/viewer-build.properties', 'version=0.11.0\n')
            output = root / 'desktop.cdx.json'
            write_bom(output, 'EA-PDF desktop viewer', [], [jar], version=desktop_version(jar))
            inventory = json.loads(output.read_text())
            self.assertEqual('0.11.0', inventory['metadata']['component']['version'])
            self.assertEqual('viewer.jar', inventory['components'][0]['name'])

    def test_maven_annotations_preserve_artifact_path_and_classifier(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            jar = root / 'artifacts -- module cache' / 'sample-1.0-data.jar'
            jar.parent.mkdir()
            with ZipFile(jar, 'w'):
                pass
            dependencies = root / 'dependencies.txt'
            line = f'example:sample:jar:data:1.0:runtime:{jar}'
            dependencies.write_text(line + '\n')
            expected = maven_components(dependencies)
            self.assertEqual('pkg:maven/example/sample@1.0?classifier=data', expected[0]['purl'])

            for annotation in (' (optional)', ' -- module example.sample [auto]',
                               ' (optional) -- module example.sample (auto)'):
                with self.subTest(annotation=annotation):
                    dependencies.write_text(line + annotation + '\n')
                    self.assertEqual(expected, maven_components(dependencies))

            dependencies.write_text(line + '\x1b[36m -- module example.sample [auto]\x1b[m\n')
            self.assertEqual(expected, maven_components(dependencies))
