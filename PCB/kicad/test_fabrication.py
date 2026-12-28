"""Fault-injection checks against in-memory copies of the published CAM files."""
from pathlib import Path
from tempfile import TemporaryDirectory
import csv
import shutil
import unittest

from shapely.geometry import box
from generate_kicad_and_jlcpcb import Board, dimensions, OUT, WORK, assembly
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
        self.assertEqual(16,assembly_check(self.b,OUT)['CPL_checked_against_KiCad'])

    def test_slim_bom(self):
        for suffix in ('.csv','_BothSides.csv'):
            with (OUT/('BOM_JLCPCB'+suffix)).open(encoding='utf-8-sig', newline='') as f:
                parts = {ref:(r['Comment'],r['Footprint'],r['LCSC Part #'])
                         for r in csv.DictReader(f) for ref in r['Designator'].split(',')}
            self.assertEqual(('1uF','C_0402','C52923'),parts['C5'])
            self.assertEqual(parts['C4'],parts['C5'])
            for ref in ('C1','C2','C7','C8'):
                self.assertEqual(('22uF 6.3V','C_0603','C710887'),parts[ref])
            self.assertEqual('C167741',parts['L2'][2])
        self.assertFalse((OUT/'FirstArticle_C5_1uF').exists())

    def test_firmware_contract(self):
        b=self.b
        expected={3:'VDC_BUS',4:'VSW',5:'VBAT',12:'USB_DP',13:'USB_DM',17:'BOOT',
                  18:'X32MO',19:'X32MI',20:'VINTA',21:'RF_ANT',22:'VDC_BUS',28:'PWM_BUZ',29:'GND'}
        self.assertEqual(expected,{i:b.pads[f'U1.{i}'].net for i in range(1,30) if b.pads[f'U1.{i}'].net})
        for i,(x,y,net) in enumerate([(-11.6,5.8,'VBAT'),(-11.6,3.8,'GND'),(11.6,6.2,'USB_DM'),
                                      (11.6,4.2,'USB_DP'),(11.6,2.2,'BOOT')],1):
            pad=b.pads[f'TP{i}.1']
            self.assertEqual((net,(x,y),'B.Cu',1.2,True),(pad.net,pad.pos,pad.layer,pad.w,pad.circle))
            self.assertGreater(x*x+(y+3.2)**2,10.6**2)
            self.assertLess(y+.6,b.d['pcb']['antenna_keepout']['y_min'])
        self.assertEqual((28.,.60),(b.d['pcb']['size_xy'],b.d['pcb']['thickness']))

    def test_new_land_patterns(self):
        b=self.b
        for ref in ('C1','C2','C7','C8'):
            self.assertEqual(['VBAT','GND'],[b.pads[ref+'.'+p].net for p in '12'])
        l,r=b.pads['L2.1'],b.pads['L2.2']
        self.assertEqual((.8,2.7),(l.w,l.h))
        self.assertAlmostEqual(1.50,r.pos[0]-l.pos[0]-l.w)
        self.assertEqual((3.,3.5,5.),(b.pads['BT1.1'].w,b.pads['BT1.1'].h,b.pads['BT1.2'].h))
        self.assertEqual('C52923',b.parts['C5'].code)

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
