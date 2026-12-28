"""Verify independent JLCEDA Pro 4.x exports against the shared board definition.

Usage: python verify_native.py capture_base [--project path] [--reference-net path]
Requires <capture_base>.pcb.json, .sch.json, and .zip (editor Gerber output).
The JSON fields are the JLCEDA API readback, not extracted from the KiCad board.
See README.md. Only --publish replaces verification/easyeda.json.
"""
from pathlib import Path
from collections import Counter
import argparse
import hashlib
import json
import math
import sqlite3
import tempfile
import zipfile
from datetime import datetime, timezone, timedelta

from gerbonara import GerberFile, ExcellonFile
from gerbonara.utils import MM
from shapely.geometry import Polygon, Point, box
from shapely.ops import linemerge
from shapely.affinity import translate

from generate_kicad_and_jlcpcb import Board, dimensions, check, HERE, OUT, F
import verify_fabrication as vf


def read(path):
    return json.loads(path.read_bytes())


def pins(rows):
    return {entry['props']['Designator']+'.'+number:pin['net']
            for entry in rows.values() for number,pin in entry['pinInfoMap'].items()
            if entry['props']['Designator'].startswith(('U1','TP'))}


def trace_key(net,layer,width,a,b):
    ends = sorted(tuple(round(n,4) for n in v) for v in (a,b))
    return net,layer,round(width,4),tuple(ends)


def data_check(b, data, sch, ref_nets):
    check(not data['drc'] and data['detailed']['state']=='passed' and
          data['detailed']['totalCount']==data['detailed']['failedItems']==0 and
          not data['detailed']['violations'], 'Native DRC')
    check(not data['rats']['items'] and data['rats']['total']==0,'Unrouted nets')
    warnings=[]
    for group in sch['erc']:
        check(group['type']=='warn' and group['rule']=='ATTRMATCHCODE',str(group))
        names=[ref['name'].split('(')[0] for ref in group['primitives']]
        check(set(names)<=set(b.selection),'Unknown attribute warning')
        warnings.append(dict(rule=group['rule'],refs=names))
    pcb=data['net']['components']
    schematic=sch['net']['components']
    check(set(pcb)==set(schematic) and len(pcb)==len(b.parts)==26,'Native symbol links')
    components={p['designator']:p for p in data['parts']}
    check(len(components)==len(data['parts']) and set(components)==set(b.parts),'Missing components')
    check(set(data['nets'])=={p.net for p in b.pads.values() if p.net},'Native nets')
    check(len(data['pads'])==len(b.pads),'Native pads')
    pad_index={p['primitiveId']:p for p in data['pads']}
    check(len(pad_index)==len(b.pads),'Duplicated pad id')
    centres,lcsc,mpn,models={},{},{},[]
    for key,item in schematic.items():
        ref=item['props']['Designator']
        source=pcb[key]
        part=b.parts[ref]
        pb=components[ref]
        for field in ('Unique ID','Device','Footprint','Channel ID','Designator','Supplier Part',
                      'Manufacturer Part','Manufacturer','FootprintName'):
            check(source['props'].get(field)==item['props'].get(field),ref+' '+field)
        check(bool(pb['addIntoBom'])==(ref in b.selection),ref+' BOM')
        check(pb['supplierId']==part.code,ref+' order code')
        check(pb['layer']==(1 if part.layer==F else 2),ref+' surface')
        loc=[round(pb[d]*.0254,5) for d in ('x','y')]
        check(math.dist(loc,part.pos)<.00001 and abs((pb['rotation']-part.angle+180)%360-180)<.0001,
              ref+' position/rotation')
        centres[ref]=loc
        if pb.get('model3D',{}).get('uuid'):
            models.append(ref)
        if ref in b.selection:
            spec=b.selection[ref]
            fields=source['props']
            check(fields['Manufacturer']==spec['vendor'] and fields['Manufacturer Part']==spec['mpn']
                  and fields['Supplier Part']==spec['lcsc'] and fields['FootprintName']==spec['native_land']
                  and part.fp==spec['land'],ref+' SKU/land')
            lcsc[ref]=fields['Supplier Part']
            mpn[ref]=fields['Manufacturer Part']
        expected={p.pin:p.net for p in b.pads.values() if p.ref==ref}
        for entry in (item,source):
            check({i:v['net'] for i,v in entry['pinInfoMap'].items()}==expected,ref+' nets')
        check({x['padNumber']:x['net'] for x in pb['pads']}==expected,ref+' terminal nets')
        for x in pb['pads']:
            pd=pad_index.pop(pb['primitiveId']+x['primitiveId'])
            pad=b.pads[ref+'.'+pd['padNumber']]
            # The editor rounds pad sizes and via diameters to 0.1 mil.
            check(math.dist(pad.pos,(pd['x']*.0254,pd['y']*.0254))<.002, pad.label+' center')
            check(pd['net']==pad.net and pd['layer']==pb['layer'],pad.label+' layer')
            w,h=[v*.0254 for v in pd['pad'][1:3]]
            if abs(round(pd['rotation']/90))%2:
                w,h=h,w
            check(max(abs(w-pad.w),abs(h-pad.h))<.0014 and pad.circle==(pd['pad'][0]=='ELLIPSE'),
                  pad.label+' land')
    check(not pad_index and set(models)==set(b.selection),'3D linkage or pad count')
    check(len(ref_nets)==34 and pins(schematic)==pins(pcb)==ref_nets,'R1.1 fixture contract')
    tracks=Counter(trace_key(x['net'],x['layer'],x['lineWidth']*.0254,
                             [x['startX']*.0254,x['startY']*.0254],
                             [x['endX']*.0254,x['endY']*.0254]) for x in data['lines'])
    expected=Counter(trace_key(t.net,1 if t.layer==F else 2,t.width,t.start,t.end) for t in b.tracks)
    check(tracks==expected,'Native trace mismatch')
    check(len(data['vias'])==len(b.vias),'Native via count')
    for v in b.vias:
        x=next(i for i in data['vias'] if math.dist((i['x']*.0254,i['y']*.0254),v.pos)<.00001)
        check(x['net']==v.net and abs(v.drill-x['holeDiameter']*.0254)<.0014 and
              abs(v.diameter-x['diameter']*.0254)<.0014,'Native via '+str(v))
    check({(p['layer'],p['net']) for p in data['pours']}=={(1,'GND'),(2,'GND')}
          and len(data['pours'])==len(data['poured'])==2,'Saved pours')
    return {'strict_pcb_drc_issues':data['detailed']['totalCount'],'schematic_errors':0,
            'schematic_warnings':warnings,'unrouted':data['rats']['total'],'nets':data['nets'],
            'pads':len(data['pads']),'traces':len(data['lines']),'vias':len(data['vias']),
            'copper_regions':len(data['poured']),'native_components':len(components),
            '3D_references':len(models),'project_centres_mm':centres,'lcsc':lcsc,'mpn':mpn,
            'U1_TP_pins_matched_to_R11':len(ref_nets),
            'pinned_nets':{k:v for k,v in ref_nets.items() if v}}

def native_cam(board, archive):
    layers={}
    with zipfile.ZipFile(archive) as source, tempfile.TemporaryDirectory() as work:
        check(source.testzip() is None,'Native CAM archive')
        for name in source.namelist():
            ext=Path(name).suffix[1:].lower()
            # JLCEDA includes a redundant via-only drill file.
            if ext not in vf.EXTENSIONS or '_Via.' in name:
                continue
            check(ext not in layers, 'Duplicated CAM layer')
            tmp=Path(work)/('source.'+ext)
            tmp.write_bytes(source.read(name))
            gerb=(ExcellonFile if ext=='drl' else GerberFile).open(tmp)
            ps=[p for o in gerb.objects for p in o.to_primitives(unit=MM)]
            if ext=='gko':
                loop=linemerge([vf.centerline(p) for p in ps])
                check(len(ps)==12 and loop.is_ring,'Native outline')
                layers[ext]=Polygon(loop)
            else:
                layers[ext]=translate(vf.flatten(ps),vf.ORIGIN,vf.ORIGIN)
    check(set(layers)==vf.EXTENSIONS,'Missing layers')
    ref,_=vf.parse(OUT/'HuangTag_Gerber.zip')
    delta={ext:round(layers[ext].symmetric_difference(ref[ext]).area,7) for ext in sorted(layers)}
    for ext in ('gko','gtp','gbp','drl'):
        check(delta[ext]<=.00001,'Native outline, stencil or drill '+ext)
    check(len(vf.polygons(layers['drl']))==len(board.vias),'Drill count')
    silk={}
    envelope={}
    for prefix in ('gt','gb'):
        for ext in (prefix+'l',prefix+'s'):
            a,b=layers[ext],ref[ext]
            # Independent zone fillets differ by several microns. Test both
            # inclusions explicitly. Actual copper clearances are measured
            # separately by vf.components with the full 0.15 mm design rule.
            envelope[ext]=round(a.boundary.hausdorff_distance(b.boundary),7)
            check(envelope[ext] <= .010 and a.buffer(.010).covers(b) and b.buffer(.010).covers(a),
                  'Layer outside 10 um envelope '+ext)
        silk[prefix+'o']=round(layers[prefix+'o'].distance(layers[prefix+'s']),5)
        check(silk[prefix+'o']>=.15,'Silk to mask')
        check(layers[prefix+'l'].distance(layers['gko'].boundary)>=.299,'Copper to edge')
    for num in (1,2):
        center=Point(board.pads['PZ1.'+str(num)].pos)
        check(layers['gts'].covers(center) and layers['gtp'].distance(center)>.75,'PZ1 paste')
    rf=layers['gbl'].intersection(box(-15,board.d['pcb']['antenna_keepout']['y_min'],15,15))
    check(rf.is_empty,'Rear copper in RF zone')
    for name in ('C10.1','C10.2','C11.1','C11.2'):
        land=board.pads[name].shape()
        check(layers['gtp'].disjoint(land) and layers['gts'].buffer(.001).covers(land),name+' DNP land')
    windows=vf.polygons(layers['gts'])
    web=min(a.distance(b) for i,a in enumerate(windows) for b in windows[:i])
    crystal,feed=(next(a for a in windows if a.contains(Point(board.pads[k].pos))) for k in ('Y1.1','C6.2'))
    gap=crystal.distance(feed)
    check(web>=.1499 and gap>=.2599,'Native mask web or crystal to radio gap')
    return dict(top_mask_web_mm=round(web,6),y1_to_c6_mask_mm=round(gap,6),rf_dnp_paste_openings=0,gerber_plus_drill=len(layers),profile_bbox_mm=list(layers['gko'].bounds),
                clearance_mm=vf.components(board,layers,False),functional_nets=vf.components(board,layers,True),
                rear_rf_copper_mm2=rf.area,layer_symmetric_deltas_vs_KiCad_mm2=delta,
                legend_to_mask_mm=silk, PZ1_stencil_openings=0, boundary_max_mm=envelope)


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('capture_base')
    parser.add_argument('--project',type=Path,default=HERE.parent/'HuangTag.eprj2')
    parser.add_argument('--reference-net',type=Path,help='Override pinned R1.1 reference with JLCEDA PCB netlist')
    parser.add_argument('--publish',action='store_true')
    args=parser.parse_args()
    base=args.capture_base
    board=Board(dimensions())
    data=read(Path(base+'.pcb.json'))
    sch=read(Path(base+'.sch.json'))
    ref=(pins(read(args.reference_net)['components']) if args.reference_net else
         read(HERE/'verification/firmware_pins_R11.json')['pins'])
    model=args.project.resolve()
    with sqlite3.connect(model.as_uri()+'?mode=ro&immutable=1',uri=True) as db:
        check(db.execute('PRAGMA integrity_check').fetchone()==('ok',),'Corrupt native project')
    db.close()
    report=data_check(board,data,sch,ref)
    report['fabrication']=native_cam(board,Path(base+'.zip'))
    report.update(application='JLCEDA Pro 4.1.126',
                  checked=datetime.fromtimestamp(data['detailed']['checkedAt']/1000,
                                                 timezone(timedelta(hours=8))).isoformat(timespec='seconds'),
                  archive_sha256=hashlib.sha256(model.read_bytes()).hexdigest(),
                  checks=['SQLite integrity','reopen local project copy','strict PCB DRC','schematic DRC',
                          'schematic + PCB netlists and SKU fields','pads, placement, tracks, vias and fills',
                          'native and KiCad CAM geometry, drills, solder paste and connectivity'],
                  model_note='PZ1 generic disc is illustrative. Use the independent wired STEP for assembly.')
    print('PASS',report['native_components'],'parts,',report['pads'],'pads,',report['traces'],'tracks,',
          len(report['lcsc']),'catalogued positions,',report['U1_TP_pins_matched_to_R11'],'legacy pins')
    print('Native schematic warnings:',report['schematic_warnings'])
    print('Native fabrication:',report['fabrication'])
    if args.publish:
        check(model==(HERE.parent/'HuangTag.eprj2').resolve(),'Publish only the main project')
        (HERE/'verification/easyeda.json').write_text(json.dumps(report,indent=2,ensure_ascii=False)+'\n','utf8')


if __name__=='__main__':
    main()
