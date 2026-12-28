"""Fault-injection checks against in-memory copies of the published CAM files."""
from pathlib import Path
from tempfile import TemporaryDirectory
import csv
import math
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
        self.assertEqual(17,assembly_check(self.b,OUT)['CPL_checked_against_KiCad'])
        self.assertEqual((70,2),(data['F.Cu']['stencil_apertures'],data['B.Cu']['stencil_apertures']))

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

    def test_xtal_3225_and_case(self):
        y = self.b.parts['Y1']
        self.assertEqual(('C37635387','Crystal_3225_4P',270), (y.code,y.fp,y.angle))
        expected=[(-.95,1.15,'X32MI'),(-.95,-1.15,'GND'),(.95,-1.15,'X32MO'),(.95,1.15,'GND')]
        for pin,(dx,dy,net) in enumerate(expected,1):
            p=self.b.pads[f'Y1.{pin}']
            self.assertEqual((1.10,1.30,net),(p.w,p.h,p.net))
            self.assertAlmostEqual(dx,p.pos[0]-y.pos[0])
            self.assertAlmostEqual(dy,p.pos[1]-y.pos[1])
        for net in ('X32MI','X32MO'):
            self.assertEqual({'F.Cu'},{t.layer for t in self.b.tracks if t.net==net})
            self.assertFalse(any(v.net==net for v in self.b.vias))

    def test_local_vdcia_bypass(self):
        b=self.b
        self.assertEqual(('C1525','100nF 16V X7R'),(b.parts['C9'].code,b.parts['C9'].value))
        self.assertEqual(['VDC_BUS']*3+['GND'],[b.pads[k].net for k in ('U1.3','U1.22','C9.1','C9.2')])
        # Trace from pin 22 to the capacitor must exist entirely on the top face.
        tap=next(t.end for t in b.tracks if t.start==b.pads['U1.22'].pos and t.net=='VDC_BUS' and t.layer=='F.Cu')
        self.assertTrue(any(t.start==tap and t.end==b.pads['C9.1'].pos and t.layer=='F.Cu'
                            and t.net=='VDC_BUS' for t in b.tracks))
        distance=math.dist(tap,b.pads['U1.22'].pos)+math.dist(tap,b.pads['C9.1'].pos)
        self.assertLess(distance,1.2)
        self.assertLess(min(math.dist(b.pads['C9.2'].pos,v.pos) for v in b.vias if v.net=='GND'),.65)

    def test_unpopulated_rf_shunts(self):
        self.assertEqual('C17168',self.b.parts['C6'].code)
        for ref,net in [('C10','RF_ANT'),('C11','RF_FEED')]:
            self.assertFalse(self.b.parts[ref].smt)
            self.assertEqual('DNP',self.b.parts[ref].value)
            for pin,node in [(1,net),(2,'GND')]:
                p=self.b.pads[f'{ref}.{pin}']
                self.assertEqual(node,p.net)
                self.assertTrue(self.layers['gts'].buffer(.001).covers(p.shape()))
                self.assertTrue(self.layers['gtp'].disjoint(p.shape()))
        for fn in OUT.glob('*.csv'):
            with fn.open(encoding='utf-8-sig',newline='') as stream:
                refs={ref for row in csv.DictReader(stream) for ref in row['Designator'].split(',')}
                self.assertFalse(refs & {'PZ1','C10','C11'})
                self.assertIn('C9',refs)

    def test_wrong_rf_paste(self):
        bad=self.layers.copy()
        bad['gtp']=bad['gtp'].union(self.b.pads['C10.1'].shape())
        with self.assertRaisesRegex(ValueError,'Stencil'):
            verify_layers(self.b,bad,self.ps)

    def test_usb_and_pwm_paths(self):
        def length(net):
            return sum(math.dist(t.start,t.end) for t in self.b.tracks if t.net==net)
        self.assertLess(abs(length('USB_DP')-length('USB_DM')),.1)
        for net in ('USB_DP','USB_DM'):
            self.assertEqual(1,sum(v.net==net for v in self.b.vias))
            self.assertLess(length(net),16.)
        self.assertLess(length('PWM_BUZ'),23.)

    def test_soldermask_and_annular_rings(self):
        from verify_fabrication import polygons, Point
        b=self.b
        p,q=b.pads['Y1.1'],b.pads['C6.2']
        self.assertAlmostEqual(.31,p.shape().distance(q.shape()))
        mask=polygons(self.layers['gts'])
        closest=min(a.distance(b) for i,a in enumerate(mask) for b in mask[:i])
        self.assertGreaterEqual(closest,.15-1e-6)
        windows=[next(obj for obj in mask if obj.contains(Point(pad.pos))) for pad in (p,q)]
        self.assertAlmostEqual(.26,windows[0].distance(windows[1]),places=4)
        self.assertEqual(35,len(b.vias))
        for v in b.vias:
            self.assertGreaterEqual((v.diameter-v.drill)/2,.15-1e-6)

    def test_panel_coordinate_error(self):
        import build_panel as fab
        with TemporaryDirectory(dir=WORK) as tmp:
            path=Path(tmp)
            for name in (fab.CPL,fab.BOM):shutil.copyfile(fab.DEST/name,path/name)
            table=fab.readcsv(path/fab.CPL)
            next(r for r in table if r[0]=='U401')[1]='11.3000mm'
            with (path/fab.CPL).open('w',newline='',encoding='utf8') as f:csv.writer(f).writerows(table)
            with self.assertRaisesRegex(ValueError,'U401 panel position'):
                fab.verify_smt(self.b,path)

    def test_supply_open(self):
        layers = self.layers.copy()
        layers['gbl']=layers['gbl'].difference(box(-3.84,6.54,-3.76,6.88))
        with self.assertRaisesRegex(ValueError,'VDC_BUS'):
            components(self.b,layers,False)

    def test_usb_short(self):
        layers = self.layers.copy()
        layers['gtl']=layers['gtl'].union(box(2.96,1.90,3.04,2.44))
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
