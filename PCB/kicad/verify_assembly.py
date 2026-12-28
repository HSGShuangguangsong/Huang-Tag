"""Run the unmodified CAD generator with the placed dimensions in a private build directory."""
import os
import json
import shutil
import subprocess
import sys

from shapely.geometry import Point, box
from shapely.affinity import rotate
from generate_kicad_and_jlcpcb import Board, dimensions, HERE, CAD, WORK, CHANGES, check

CHECKS = HERE/'verification'

def main():
    b = Board(dimensions())
    d = b.d
    # Run exactly the project's CAD source with its normal relative directory structure.
    isolated = WORK/'fit'
    source = isolated/'3D'/'source'
    for path in [source, CHECKS]:
        path.mkdir(parents=True,exist_ok=True)
    code = 'generate_cad_and_pcb_sync.py'
    for module in (code, 'shell_model.py'):
        shutil.copyfile(CAD/module, source/module)
    (source/'dimensions.json').write_text(json.dumps(d,indent=2),encoding='utf-8')
    result = subprocess.run([sys.executable,'-B',str(source/code)], cwd=isolated, stdout=subprocess.PIPE,
                            encoding='utf8', errors='replace',env={**os.environ,'PYTHONIOENCODING':'utf-8'})
    report = result.stdout.replace(str(isolated),'<fit>')
    print(report)
    result.check_returncode()
    c = d['components_top']
    a = d['acoustics_piezo']
    shapes = {}
    for k,part in c.items():
        x,y,w,h = (part[n] for n in ('x','y','w','h'))
        shape = rotate(box(x-w/2,y-h/2,x+w/2,y+h/2),part['rotation_deg'],origin=(x,y))
        check(b.outline.contains(shape) and not b.keepout.intersects(shape) and not b.disc.intersects(shape),k)
        shapes[k] = shape
    bat = b.bat
    cell = Point(bat['center_x'],bat['center_y']).buffer(bat['diameter']/2,quad_segs=128)
    floor_gap = d['pcb']['z_bottom'] - d['enclosure']['bottom_floor_thickness'] - bat['clip_total_height']
    check(floor_gap>0,'battery clip height')
    # Check the manufacturer's unequal wings as well as the source CAD's symmetric envelope.
    clip_window=box(-13.3,-6.4,13.3,0)
    # Maximum width of body and tabs including their 0.3 mm overall width tolerance.
    clip=box(-10.6,-7.8,10.6,1.4).union(box(-12.6,-5.3,12.6,-1.1))
    check(b.outline.contains(clip) and clip.disjoint(b.keepout),'Clip body')
    check(d['pcb']['z_bottom']-d['enclosure']['bottom_floor_thickness']>3.75+.20,'Clip max height')
    for label in ('BT1.1','BT1.2'):
        p = b.pads[label].shape()
        check(clip_window.contains(p) and not b.keepout.intersects(p),label)
    check(all(not b.pads[f'TP{i}.1'].shape().intersects(cell) for i in range(1,6)),'TP/cell')
    dist = min((s.distance(b.disc),k) for k,s in shapes.items())
    rf = min((s.distance(b.keepout),k) for k,s in shapes.items())
    pair = min((x.distance(y),i,j) for i,x in shapes.items() for j,y in shapes.items() if i<j)
    z = min((a['z_chamber_top']-d['pcb']['z_top']-p['z_height'],k) for k,p in c.items())
    extra = {'cad_exit':0, 'placement_changes_xy_angle':CHANGES, 'min_top_body_to_ring_mm':dist,
             'min_top_body_to_RF_mm':rf,'min_body_gap_mm':pair,'min_top_ceiling_mm':z,
             'nominal_clip_floor_gap_mm':round(floor_gap,4),'clip_3p95mm_gap_before_solder_mm':0.05,'component_envelopes':c,
             'test_pads':d['isp_test_pads_bottom']}
    print(json.dumps({k:v for k,v in extra.items() if k.startswith(('min_','nominal'))},indent=2))
    (CHECKS/'fit.json').write_text(json.dumps(extra,indent=2)+'\n',encoding='utf8')
    (CHECKS/'cad_sync.txt').write_text(report.split('Generated STLs')[0].strip()+'\n',encoding='utf8')
    shutil.copyfile(isolated/'3D'/'output'/'assembly_preview.png',CHECKS/'assembly_preview.png')

if __name__ == '__main__':
    main()
