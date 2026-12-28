"""Exercise the local release workflow without using the project's signing key."""
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'tools'))
import build


class ReleaseVersionTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.dist = Path(work.name)
        swap = patch.object(build, 'out', self.dist)
        swap.start()
        self.addCleanup(swap.stop)
        self.ota = self.dist / 'ota'
        self.ota.mkdir()
        self.manifest = self.ota / 'firmware.json'
        self.record('1.3')

    def record(self, name):
        self.manifest.write_text(json.dumps(dict(
            format='HTF1', board='HT11', chip='CH592F', versionName=name,
            versionCode=build.version(name))), encoding='utf8')

    def test_skip_existing_ota_and_usb(self):
        self.assertEqual(build.next_ota(), 260)
        (self.ota / 'HuangTag_R11_1.4.bin').touch()
        self.assertEqual(build.next_ota(), 261)
        (self.dist / 'HuangTag_R11_USB_1.6.hex').touch()
        self.assertEqual(build.next_ota(), 263)

    def test_version_bounds_and_bad_manifest(self):
        self.record('1.255')
        self.assertEqual(build.next_ota(), 512)
        self.record('255.255')
        with self.assertRaises(ValueError):
            build.next_ota()
        self.manifest.write_text('{"versionName":"1.0"}', encoding='utf8')
        with self.assertRaises(ValueError):
            build.next_ota()

    def test_never_replace_a_version_or_roll_back(self):
        before = self.manifest.read_bytes()
        for path in (self.ota/'HuangTag_R11_1.3.bin', self.dist/'HuangTag_R11_USB_1.3.hex'):
            build.save_release(path, b'first')
            build.save_release(path, b'first')
            with self.assertRaises(ValueError):
                build.save_release(path, b'different')
            self.assertEqual(path.read_bytes(), b'first')
        with self.assertRaises(ValueError):
            build.publish(None, build.version('1.2'))
        self.assertEqual(self.manifest.read_bytes(), before)


if __name__ == '__main__':
    unittest.main()
