"""Cross-editor BOM, procurement, wire polarity and negative control tests."""
import csv
import json
import shutil
import unittest
from copy import deepcopy
from pathlib import Path
from tempfile import TemporaryDirectory

from check_selection import CART, by_ref, check_bom, read, shopping_csv, verify
from generate_kicad_and_jlcpcb import Board, dimensions, HERE, OUT, WORK
from verify_fabrication import assembly_check
from verify_release import check_fields, wire_fit


class SelectionChecks(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.snapshot=read()
        cls.parts=by_ref(cls.snapshot)
        cls.board=Board(dimensions())
        cls.a=cls.board.d['acoustics_piezo']
        cls.wires=json.loads((HERE.parents[1]/'3D/output/piezo_fit.json').read_bytes())

    def test_purchase_list(self):
        self.assertEqual(self.parts,check_bom(self.snapshot))
        self.assertEqual(shopping_csv(self.snapshot).decode('utf-8-sig'),CART.read_text('utf-8-sig'))
        with CART.open('r',encoding='utf-8-sig',newline='') as stream:
            rows=list(csv.reader(stream))[1:]
        self.assertEqual(14,len(rows))
        self.assertEqual(18,sum(int(row[4]) for row in rows))
        for row in rows:
            qty,pack,buy=map(int,row[4:7])
            self.assertEqual(0,buy%pack)
            self.assertGreaterEqual(buy,qty*5)
            self.assertEqual(len(row[3].split(',')),qty)
            self.assertTrue(row[12].startswith('https://item.szlcsc.com/'))

    def test_bare_disc_substitution(self):
        piezo=dict(self.parts['PZ1'],lcsc='C48542887',mpn='FT-15T-6.0A1')
        with self.assertRaisesRegex(ValueError,'Wired PZ1'):
            verify(piezo)

    def test_clip_not_for_reflow_on_top(self):
        bad=dict(self.parts['BT1'],mount='Top')
        with self.assertRaisesRegex(ValueError,'placement'):
            verify(bad)

    def test_wrong_xtal_esr(self):
        bad=deepcopy(self.parts['Y1'])
        bad['parameters']['等效串联电阻(ESR)']='80Ω'
        bad['parameters']['unrelated']='30Ω'
        with self.assertRaisesRegex(ValueError,'Y1 exact ESR'):
            verify(bad)

    def test_wrong_c9(self):
        with self.assertRaisesRegex(ValueError,'VDCIA'):
            verify(dict(self.parts['C9'],lcsc='C52923'))

    def test_missing_inventory(self):
        bad=dict(self.parts['PZ1'],totalStockNumber=0)
        with self.assertRaisesRegex(ValueError,'unavailable'):
            verify(bad)

    def test_interchanged_isat_and_irms(self):
        p=deepcopy(self.parts['L2'])
        p['parameters'].update({'饱和电流(Isat)':'290mA','额定电流':'230mA'})
        with self.assertRaisesRegex(ValueError,'saturation'):
            verify(p)

    def test_native_and_kicad_fields(self):
        native=json.loads((HERE/'verification/easyeda.json').read_bytes())
        self.assertEqual({ref:p['lcsc'] for ref,p in self.parts.items()},native['lcsc'])
        self.assertEqual({ref:p['mpn'] for ref,p in self.parts.items()},native['mpn'])
        for ext in ('pcb','sch'):
            check_fields(HERE/('huang_tag.kicad_'+ext),self.parts)
        self.assertEqual('C56374388',self.board.parts['PZ1'].code)
        self.assertFalse(self.board.parts['PZ1'].smt)

    def test_wire_contact_and_orientation(self):
        wire_fit(self.board,self.a,self.wires)
        self.assertEqual(('PZ_SW',(7.34,1.24)),(self.board.pads['PZ1.1'].net,self.board.pads['PZ1.1'].pos))
        self.assertEqual(('GND',(9.75,-5.5)),(self.board.pads['PZ1.2'].net,self.board.pads['PZ1.2'].pos))
        self.assertEqual((10.78,-7.65),self.board.parts['D1'].pos)
        self.assertGreater(self.board.pads['D1.1'].pos[0],self.board.pads['D1.2'].pos[0])
        self.assertEqual({'D1.1','Q1.3','L2.1','PZ1.1'},
                         {k for k,x in self.board.pads.items() if x.net=='PZ_SW'})

    def test_swapped_leads(self):
        bad=deepcopy(self.wires)
        bad['leads']={'PZ+':self.wires['leads']['PZ-'],'PZ-':self.wires['leads']['PZ+']}
        with self.assertRaisesRegex(ValueError,'Wrong lead'):
            wire_fit(self.board,self.a,bad)

    def test_pinched_lead(self):
        bad=deepcopy(self.wires)
        bad['leads']['PZ-']['to_pcb_at_stop_except_solder']=0
        with self.assertRaisesRegex(ValueError,'Lead collision'):
            wire_fit(self.board,self.a,bad)

    def test_correct_code_but_old_land(self):
        WORK.mkdir(exist_ok=True)
        with TemporaryDirectory(dir=WORK) as tmp:
            for src in OUT.glob('*.csv'):
                shutil.copyfile(src,Path(tmp)/src.name)
            path=Path(tmp)/'BOM_JLCPCB.csv'
            path.write_text(path.read_text('utf8').replace('C_0603','C_0805'),'utf8')
            with self.assertRaisesRegex(ValueError,'BOM description/footprint C1'):
                assembly_check(self.board,Path(tmp))

    def test_machine_placed_piezo(self):
        WORK.mkdir(exist_ok=True)
        with TemporaryDirectory(dir=WORK) as tmp:
            for src in OUT.glob('*.csv'):
                shutil.copyfile(src,Path(tmp)/src.name)
            with (Path(tmp)/'BOM_JLCPCB_BothSides.csv').open('a',encoding='utf8',newline='') as f:
                csv.writer(f).writerow(['FT-15T-6.0A1-26','PZ1','PZ_DISC_15MM_WIRED','C56374388'])
            with self.assertRaisesRegex(ValueError,'BOM/CPL disagreement'):
                assembly_check(self.board,Path(tmp))


if __name__=='__main__':
    unittest.main()
