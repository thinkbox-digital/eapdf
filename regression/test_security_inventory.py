from pathlib import Path
import json
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile

from scripts.security_inventory import desktop_version, maven_components, write_bom


class SecurityInventoryTests(unittest.TestCase):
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
