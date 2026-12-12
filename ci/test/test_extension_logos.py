from __future__ import annotations

import json
from pathlib import Path
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'ci/distribution/resources'))
import prepare_extension_logos as logos


class ExtensionLogosTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.scripts = self.root / 'scripts'
        self.scripts.mkdir()
        self.plugin = self.root / 'demo'
        self.plugin.mkdir()
        self.source = self.plugin / 'icon.svg'
        self.source.write_text('<svg/>')
        self.manifest = {'toolpkg_id': 'demo.bundle', 'logo': 'mark',
                         'resources': [{'key': 'mark', 'path': 'icon.svg'}]}
        self.catalog = {'packs': [
            {'extension': {'kind': 'sandbox', 'packageNames': ['Super_Admin']}},
            {'extension': {'kind': 'plugin', 'source': 'demo', 'packageNames': ['demo.bundle', 'child']}},
        ]}

    def collect(self):
        (self.plugin / 'manifest.json').write_text(json.dumps(self.manifest))
        return logos.collect(self.catalog, self.root, self.scripts)

    def test_offline_assets_are_keyed_by_the_exact_primary_name(self):
        script = self.scripts / 'Super_Admin.svg'
        script.write_text('<svg/>')
        (self.scripts / 'not_in_catalog.svg').write_text('<svg/>')
        self.assertEqual({'Super_Admin.svg': script, 'demo.bundle.svg': self.source}, self.collect())

    def test_undeclared_plugin_image_and_absent_script_logo_are_optional(self):
        del self.manifest['logo']
        self.assertEqual({}, self.collect())

    def test_declared_resource_must_exist_and_be_unique(self):
        for resources in ([], self.manifest['resources'] * 2, [{'key': 'mark', 'path': 'missing.svg'}]):
            with self.subTest(resources=resources), self.assertRaises(ValueError):
                self.manifest['resources'] = resources
                self.collect()

    def test_assets_are_restricted_to_the_extension_and_images(self):
        (self.root / 'outside.svg').write_text('<svg/>')
        (self.plugin / 'not-an-image.js').write_text('')
        for path in ('../outside.svg', 'not-an-image.js', str(self.source)):
            self.manifest['resources'][0]['path'] = path
            with self.subTest(path=path), self.assertRaises(ValueError):
                self.collect()

    def test_duplicate_or_invalid_catalog_names_are_rejected(self):
        for name in ('../outside', 'demo.bundle', ''):
            self.catalog['packs'][0]['extension']['packageNames'] = [name]
            with self.subTest(name=name), self.assertRaises(ValueError):
                self.collect()

    def test_real_toolpkg_manifest_uses_its_declared_artwork(self):
        examples = ROOT / 'plugins/examples'
        folder = examples / 'template_try'
        manifest = json.loads((folder / 'manifest.json').read_text())
        self.assertEqual(folder / 'resources/logo.svg', logos.plugin_logo(folder, manifest['toolpkg_id']))

    def test_super_admin_svg_is_available_before_installation(self):
        catalog = json.loads((ROOT / 'app/config/builtin-extensions.json').read_text())
        assets = logos.collect(catalog, ROOT / 'plugins/examples', ROOT / 'app/config/builtin-script-logos')
        logo = assets['super_admin.svg']
        self.assertEqual('0 0 120 120', ET.parse(logo).getroot().attrib['viewBox'])
        self.assertNotEqual(logo, assets.get('com.operit.windows_bundle.svg'))


if __name__ == '__main__':
    unittest.main()
