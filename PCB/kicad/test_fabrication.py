"""Fault-injection checks against in-memory copies of the published CAM files."""
from pathlib import Path
from tempfile import TemporaryDirectory
import csv
import shutil
import unittest

from shapely.geometry import box
from generate_kicad_and_jlcpcb import Board, dimensions, OUT, WORK
from verify_fabrication import parse, components, verify_layers, assembly_check

class ProductionChecks(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.b = Board(dimensions())
        cls.layers, cls.ps = parse(OUT/'HuangTag_Gerber.zip')

    def test_release(self):
        data = verify_layers(self.b,self.layers,self.ps)
        self.assertEqual(14,data['nets_after_virtual_NT1_cut'])
        self.assertEqual(4,data['ep_thermal_vias'])
        self.assertEqual(14,assembly_check(self.b,OUT)['CPL_checked_against_KiCad'])

    def test_supply_open(self):
        layers = self.layers.copy()
        layers['gbl']=layers['gbl'].difference(box(-.04,6.54,.04,6.88))
        with self.assertRaisesRegex(ValueError,'VDC_BUS'):
            components(self.b,layers,False)

    def test_usb_short(self):
        layers = self.layers.copy()
        layers['gtl']=layers['gtl'].union(box(2.96,2.22,3.04,2.69))
        with self.assertRaisesRegex(ValueError,'USB_'):
            components(self.b,layers,False)

    def test_missing_ifa_short(self):
        layers = self.layers.copy()
        x,y = self.b.parts['NT1'].pos
        layers['gtl']=layers['gtl'].difference(box(x-.32,y-.05,x+.32,y+.05))
        with self.assertRaisesRegex(ValueError,'GND'):
            components(self.b,layers,False)

    def test_rear_rf_copper(self):
        layers = self.layers.copy()
        layers['gbl']=layers['gbl'].union(box(-1,10,1,11))
        with self.assertRaisesRegex(ValueError,'RF keepout'):
            verify_layers(self.b,layers,self.ps)

    def test_wrong_smt_rotation(self):
        with TemporaryDirectory(dir=WORK) as tmp:
            for src in OUT.glob('*.csv'):
                shutil.copyfile(src,Path(tmp)/src.name)
            path=Path(tmp)/'CPL_JLCPCB.csv'
            with path.open(newline='',encoding='utf8') as f:
                rows=list(csv.reader(f))
            next(r for r in rows if r[0]=='D1')[-1]='0'
            with path.open('w',newline='',encoding='utf8') as f:
                csv.writer(f).writerows(rows)
            with self.assertRaisesRegex(ValueError,'D1 side/rotation'):
                assembly_check(self.b,Path(tmp))

if __name__=='__main__':
    unittest.main()
