"""Cross-check published R1.2D artifacts and collect the mechanical handoff."""
import csv
import hashlib
import json
import sqlite3
import re
import argparse
from check_selection import check_bom, shopping_csv, CART
from pathlib import Path
from zipfile import ZipFile

from generate_kicad_and_jlcpcb import Board, dimensions, check
import verify_rf

HERE = Path(__file__).resolve().parent
PCB = HERE.parent
ROOT = PCB.parent
OUT = ROOT / '3D/output'
CAM = PCB / 'jlcpcb'
R = HERE / 'verification'


def read(path):
    return json.loads(path.read_bytes())


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def compare_zip(path, folder, count):
    with ZipFile(path) as package:
        names = package.namelist()
        check(package.testzip() is None and len(set(names)) == len(names) == count, path.name)
        for name in names:
            target = (folder / name).resolve()
            check(target.is_relative_to(folder) and package.read(name) == target.read_bytes(), name)


def check_fields(path, lookup):
    """Check all per-instance properties in the generated KiCad text files."""
    is_pcb=path.suffix=='.kicad_pcb'
    start=r'(?m)^\s*\(footprint "' if is_pcb else r'(?m)^\s*\(symbol \(lib_id "'
    seen=set()
    for entry in re.split(start,path.read_text('utf8'))[1:]:
        cols=dict(re.findall(r'\(property "([^"]+)" "([^"]*)"',entry))
        ref=cols.get('Reference')
        if ref not in lookup:
            check(not cols.get('LCSC'),path.name+' unexpected order item')
            if ref in ('C10','C11'):
                check(cols.get('Assembly')=='DNP - NO STENCIL' and
                      (('exclude_from_pos_files' in entry and 'exclude_from_bom' in entry and
                        'dnp' in entry and 'F.Paste' not in entry) if is_pcb
                       else '(dnp yes)' in entry and '(in_bom no)' in entry),ref+' no fit')
            continue
        check(ref not in seen, path.name+' duplicate '+ref)
        seen.add(ref)
        sku=lookup[ref]
        for prop,field in [('LCSC','lcsc'),('MPN','mpn'),('Manufacturer','vendor'),
                           ('Assembly','mount'),('LCSC URL','product_url'),('Datasheet','specification')]:
            check(cols.get(prop)==sku[field],path.name+' '+ref+' '+prop)
        fp='HuangTag:'+sku['land']
        check((entry.split('"',1)[0] if is_pcb else cols['Footprint'])==fp,ref+' footprint')
        if ref=='C9':
            check(cols.get('Rated voltage')=='16V' and cols.get('Dielectric')=='X7R','VDCIA bypass')
        if ref=='PZ1':
            check(cols['Value']==sku['mpn'] and cols['Leads']=='1 PZ+ RED / 2 PZ- BLACK | HAND SOLDER ONLY',
                  'PZ1 wiring')
            if is_pcb:
                check('exclude_from_pos_files' in entry and 'HuangTag_PZ1_D15_Wired.step' in entry,
                      'PZ1 position exclusion or model')
    check(seen==set(lookup), path.name+' unmapped parts')


def wire_fit(board, a, wiring):
    check(wiring['part']==a['part_number'] and wiring['lcsc']==a['lcsc']
          and wiring['plate_max']==a['plate_thickness_max']
          and wiring['lead_limit_diameter']==a['lead_od_accept_max']
          and wiring['between_leads']>0, 'Wiring envelope')
    for num,name,signal in [('1','PZ+','PZ_SW'),('2','PZ-','GND')]:
        lead=wiring['leads'][name]
        pad=board.pads['PZ1.'+num]
        check(tuple(lead['path_board_xy_z_above_board'][-1][:2])==pad.pos
              and pad.net==signal and not pad.paste, 'Wrong lead end '+name)
        check(min(lead['joint_radial_reserve'], lead['to_shell'],lead['to_disc_except_solder'],
                  lead['to_pcb_at_stop_except_solder'],min(lead['to_components_at_stop'].values()))>0,
              'Lead collision '+name)


def main():
    cli=argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--check',action='store_true',help='check existing report without rewriting it')
    args=cli.parse_args()
    d = dimensions()
    board = Board(d)
    rf = verify_rf.verify(board)
    p, e, a = (d[k] for k in ('pcb','enclosure','acoustics_piezo'))
    native = read(R/'easyeda.json')
    fit = read(R/'fit.json')
    cam = read(R/'fabrication.json')
    shapes = read(OUT/'fit_report.json')
    locks = read(OUT/'lock_report.json')
    prints = read(OUT/'print_report.json')
    model = PCB/'HuangTag.eprj2'
    check(digest(model) == native['archive_sha256'], 'Reopen and recheck the changed native project')
    db = sqlite3.connect(model.as_uri()+'?mode=ro&immutable=1', uri=True)
    try:
        check(db.execute('PRAGMA integrity_check').fetchone() == ('ok',), 'Native database')
    finally:
        db.close()
    check(native['strict_pcb_drc_issues'] == native['unrouted'] == native['schematic_errors'] == 0,
          'Native electrical checks')
    display=read(R/'model_fit.json')
    check(not native['schematic_warnings'] and native['copper_regions']==2,'Native warnings or lost pours')
    check(len(board.tracks)==native['traces'] and set(native['nets'])==set(cam['pad_netlist']),'Nets or traces')
    check(display['native_sha256']==native['archive_sha256'] and display['substrate_overlaps']==0
          and display['d1_cathode']=='right','Native 3D')
    check(native['U1_TP_pins_matched_to_R11'] == 34, 'Firmware/fixture contract')
    check(cam['nets_after_virtual_NT1_cut'] == native['fabrication']['functional_nets'] == 14, 'Nets')
    check(native['pads'] == cam['schematic_pins_checked'] == len(board.pads), 'Pad count')
    check(native['vias'] == cam['drill_count'] == len(board.vias), 'Drills')
    check(native['fabrication']['rear_rf_copper_mm2'] == cam['B.Cu']['RF_window_copper_mm2'] == 0,
          'Rear antenna clearance')
    check('Found 0 DRC violations' in (R/'drc.rpt').read_text('utf8'), 'DRC')
    check('Errors 0  Warnings 0' in (R/'erc.rpt').read_text('utf8'), 'ERC')
    tests = (R/'tests.txt').read_text('utf8')
    ntests=tests.count(' ... ok')
    check(tests.rstrip().endswith('OK') and ntests>=29 and f'Ran {ntests} tests' in tests,
          'Fabrication and sourcing tests')
    gerber = CAM/'HuangTag_Gerber.zip'
    check(digest(gerber) == cam['zip_sha256'], 'CAM digest')
    compare_zip(gerber,CAM/'gerbers',10)
    compare_zip(HERE/'HuangTag_KiCad8.zip',HERE,21)
    extracted=read(R/'kicad_archive.json')
    check(extracted['archive_sha256']==digest(HERE/'HuangTag_KiCad8.zip') and
          extracted['drc']==extracted['erc']=='passed' and extracted['matching_files']==21 and
          extracted['wired_piezo_step'],'Unverified KiCad source archive')
    check(digest(HERE/'HuangTag_PZ1_D15_Wired.step')==digest(OUT/'HuangTag_PZ1_D15_Wired.step'),
          'Stale PZ1 STEP in KiCad')
    with (CAM/'BOM_JLCPCB_BothSides.csv').open(encoding='utf8') as stream:
        codes = {ref:row['LCSC Part #'] for row in csv.DictReader(stream)
                 for ref in row['Designator'].split(',')}
    catalog = read(R/'parts.json')
    lookup=check_bom(catalog)
    check(CART.read_text('utf-8-sig')==shopping_csv(catalog).decode('utf-8-sig'),'Purchasing list')
    check(codes=={k:v['lcsc'] for k,v in lookup.items() if v['mount']!='Manual'},'SMT position codes')
    check(native['lcsc']=={k:v['lcsc'] for k,v in lookup.items()} and
          native['mpn']=={k:v['mpn'] for k,v in lookup.items()},'Native codes and manufacturer parts')
    for ext in ('pcb','sch'):
        check_fields(HERE/('huang_tag.kicad_'+ext),lookup)
    wire_fit(board,a,read(OUT/'piezo_fit.json'))
    for ref,code in native['lcsc'].items():
        part = board.parts[ref]
        check(part.code == code and list(part.pos) == native['project_centres_mm'][ref],ref)
        name = next((n for n in d['components_top'] if n.startswith(ref+'_')),None)
        h = d['components_top'][name]['z_height'] if name else d['battery_cr2032']['clip_total_height']
        if ref=='PZ1':
            h=a['plate_thickness_max']
        check(h == lookup[ref]['max_z_mm'], ref+' height')
    check(fit['solid_clashes'] == 0 and fit['component_to_lid_mm'] == shapes['FDM']['component_gaps_mm'],
          'Mechanical drawings and board placement')
    check((OUT/'assembly_preview.png').read_bytes() == (R/'assembly_preview.png').read_bytes(),'Assembly preview')
    for mode in ('smooth','FDM'):
        case, sweep = shapes[mode],locks[mode]
        check(case['outside_mm'] == [e['outer_size_xy']]*2+[e['total_height']],mode+' size')
        check(case['solid_clashes'] == sweep['rigid_collisions'] == 0,mode+' clash')
        check(sweep['turn_samples'] == 51 and sweep['z_sections'] == 16,mode+' sweep')
        check(case['pcb_z_mm'] == [p['z_bottom'],p['z_top']],mode+' PCB')
        check(case['corner_radius_mm'] == e['outer_corner_radius'] and
              case['port_center_mm'] == [0,a['port_center_y']] and
              case['port_diameter_mm'] == a['sound_port_diameter'],mode+' face')
        check(4000 <= case['acoustics']['estimate_Hz'] <= 4060,mode+' resonance')
        check(prints['stl_watertight'][mode],mode+' mesh')
    check(prints['plate_matches_stl'] and prints['glb_checked'] and len(prints['lead_contacts'])==2,
          'Viewer, print plate and leads')
    check(d['version']=='1.2D','Revision')
    panel=read(R/'panel.json')
    check(panel['source_sha256']==digest(gerber) and panel['top_mounts']==64 and
          panel['layers_match_unit'] and panel['no_tabs_on_antenna_or_keys'],'Panel mapping')
    for f,expected in panel['files'].items():
        check(digest(CAM/'Panel_2x2'/f)==expected,'Stale panel file '+f)
    check(native['fabrication']['top_mask_web_mm']>=.1499 and cam['F.Cu']['min_mask_web_mm']>=.15,'Mask web')
    key_files=[model,verify_rf.REPORT,verify_rf.RF,R/'panel.json',*(CAM/'Panel_2x2'/f for f in panel['files']),CART,HERE/'HuangTag_KiCad8.zip',gerber,*sorted(CAM.glob('*.csv')),
               ROOT/'3D/HuangTag_print.3mf',ROOT/'3D/HuangTag_3D.html',OUT/'HuangTag_PZ1_D15_Wired.step',
               ROOT/'3D/source/dimensions.json',R/'parts.json',R/'tests.txt']
    summary = dict(revision='R'+d['version'],sha256={p.relative_to(ROOT).as_posix():digest(p) for p in key_files}, units='mm', outer_size_xy=e['outer_size_xy'],
        total_height=e['total_height'], corner_radius_mm=e['outer_corner_radius'],
        port_center_y=a['port_center_y'], port_diameter_mm=a['sound_port_diameter'],
        port_flare_mm=a['neck_flare'], front_roll=e['roll_front'], rear_roll=e['roll_rear'],
        split_z=e['split_z'], thickness_reduction_percent={
            h:round(100*(1-e['total_height']/float(h)),3) for h in d['previous_shell_mm3']},
        shell_volume_mm3={k:v['shell_volume_mm3'] for k,v in shapes.items()},
        shell_material_reduction_percent={k:v['material_saving_percent'] for k,v in shapes.items()},
        pcb=p, battery=d['battery_cr2032'], piezo=a, piezo_fit=read(OUT/'piezo_fit.json'), top_clearance_mm=fit['component_to_lid_mm'],
        bom=catalog['parts'], KiCad={'DRC':0,'ERC':0,'version':cam['KiCad'],'tests':ntests,'extracted':extracted},
        native=native, native_model_fit=display, fabrication=cam, fit_by_mode=shapes, locks=locks, print_readback=prints,
        panel=panel,hardware_tested=False,
        simulated_s11_db={key: {k: case[k] for k in ('s11_at_2440_db','worst_db','worst_mhz')}
                          for key,case in rf['cases'].items()},
        pending=['First board electrical and RF tests','USB ISP and BLE OTA on R1.2D',
                 'Measure received PZ1 lead OD and solder height before closing',
                 'Check PZ1 Vpp, flyback peak current and assembled SPL at 4.0 to 5.5 kHz',
                 'Installed SPL, leakage and loaded battery voltage','FDM fit and fatigue tests'])
    report=R/'release.json'
    if args.check:
        check(read(report)==json.loads(json.dumps(summary)),'Stale release report')
    else:
        report.write_text(json.dumps(summary,indent=2,ensure_ascii=False)+'\n','utf8',newline='\n')
    print('PASS R1.2D native / KiCad / CAM / component catalog / shell reports')


if __name__ == '__main__':
    main()
