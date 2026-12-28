"""Check orientation and seating of the STEP exported by the native PCB editor.

Use: python verify_models.py <local component-models STEP> [--publish]
JLCEDA's stock 3D assets are display proxies. Mechanical checks against
manufacturer limits use dimensions.json, piezo_assembly.py and verify_assembly.py.
"""
from pathlib import Path
import argparse
import hashlib
import json
import math
import sys
from OCP.STEPControl import STEPControl_Reader
from OCP.TopAbs import TopAbs_FACE, TopAbs_SOLID, TopAbs_EDGE
from OCP.BRepAdaptor import BRepAdaptor_Curve
from OCP.GeomAbs import GeomAbs_Circle
from OCP.TopoDS import TopoDS
from OCP.IFSelect import IFSelect_RetDone
from generate_kicad_and_jlcpcb import CAD, HERE, check, dimensions

sys.path.insert(0,str(CAD))
from shell_model import bounds, shapes


def measure(path):
    d=dimensions()
    rd=STEPControl_Reader()
    check(rd.ReadFile(str(path))==IFSelect_RetDone and rd.TransferRoots()>0,'STEP read')
    solids=list(shapes(rd.OneShape(),TopAbs_SOLID))
    boxes=[bounds(s) for s in solids]
    board=[b for b in boxes if b[3]-b[0]>27 and b[4]-b[1]>27]
    check(len(board)==1,'Expected one board')
    floor,top=board[0][2],board[0][5]
    check(abs(top-floor-d['pcb']['thickness'])<.03,'STEP board including surface finish')
    overlaps=[b for b in boxes if b!=board[0] and b[5]>floor+1e-4 and b[2]<top-1e-4]
    check(not overlaps,'Model enters substrate '+str(overlaps))

    def locate(name, predicate):
        matches=[(b,i) for i,b in enumerate(boxes) if predicate(b)]
        check(len(matches)==1,'Missing or ambiguous '+name)
        b,i=matches[0]
        return b,[bounds(f) for f in shapes(solids[i],TopAbs_FACE)]

    z,faces=locate('D1',lambda b:b[0]>8 and b[4]<-5 and b[3]-b[0]>3)
    check(abs(z[2]-top)<.001,'D1 feet must sit on top')
    stripe=[b for b in faces if .18<b[3]-b[0]<.25 and b[4]-b[1]>1.35 and
            abs(b[5]-b[2])<.0001 and .0005<z[5]-b[5]<.0015]
    check(len(stripe)==1 and stripe[0][0]>d['components_top']['D1_BZT52C22']['x'],'D1 cathode')
    u,faces=locate('U1',lambda b:b[1]>3 and b[3]-b[0]>3.95 and b[3]-b[0]<4.05)
    dots=[v for v in faces if .49<v[3]-v[0]<.51 and abs(v[5]-u[5])<.001 and v[3]<0 and v[1]>6]
    check(bool(dots),'U1 pin 1 must be at the upper left')
    def check_package(ref,xsize,ysize):
        desc=d['components_top'][ref]
        x,y=desc['x'],desc['y']
        part,faces=locate(ref,lambda a:abs((a[0]+a[3])/2-x)<.01 and abs((a[1]+a[4])/2-y)<.01
                          and abs(a[3]-a[0]-xsize)<.01 and abs(a[4]-a[1]-ysize)<.01)
        check(abs(part[2]-top)<.001 and part[5]-top<desc['z_height']+.001,ref+' seating and height')
        return [round(v,5) for v in [(part[0]+part[3])/2,(part[1]+part[4])/2,part[5]-top]]
    xtal=check_package('Y1_32MHz_3225',2.50,3.20)
    cap=check_package('C9_VDCIA_100nF_0402',1.0,.50)
    clip,faces=locate('BT1',lambda b:b[2]<-3)
    feet=sorted([f for f in faces if abs(f[2]-floor)<1e-4 and abs(f[5]-floor)<1e-4])
    check(len(feet)==2 and feet[0][0]<0<feet[1][0] and
          feet[0][4]-feet[0][1]>feet[1][4]-feet[1][1],'Clip direction')
    pz,faces=locate('PZ1',lambda b:14.8<b[4]-b[1]<15.2 and b[2]>top)
    # The library placeholder has a projecting lug. Use the actual circular
    # edge, not the midpoint of the asymmetric brass face's bounding box.
    a=d['acoustics_piezo']
    circular=[]
    for edge in shapes(solids[boxes.index(pz)],TopAbs_EDGE):
        curve=BRepAdaptor_Curve(TopoDS.Edge_s(edge))
        if curve.GetType()==GeomAbs_Circle:
            circle=curve.Circle()
            if abs(circle.Radius()*2-a['disc_diameter'])<.001:
                circular.append(circle.Location().Coord())
    check(bool(circular),'PZ1 missing brass arc')
    center=max(circular,key=lambda point:point[2])[:2]
    check(math.dist(center,[a['center_x'],a['center_y']])<.01 and
          abs(pz[5]-top-(a['z_piezo_top']-d['pcb']['z_top']))<.005,'PZ1 datum')
    check(any(abs(v[5]-pz[5])<.001 and v[5]-v[2]<.0001 and v[3]-v[0]>14.95
              and v[4]-v[1]>14.95 for v in faces),'PZ1 brass faces chamber')
    return dict(model_solids_including_board=len(solids), substrate_overlaps=len(overlaps),
                y1_xy_height_mm=xtal,c9_xy_height_mm=cap,
                d1_feet_to_surface_mm=round(z[2]-top,6), d1_band_x_mm=round((stripe[0][0]+stripe[0][3])/2,4),
                d1_cathode='right', u1_pin1='top left', bt1_short_foot='right in top projection',
                pz1_xy_mm=[round(v,5) for v in center], pz1_brass_above_surface_mm=round(pz[5]-top,5),
                editor_board_with_finish_mm=round(top-floor,5),ordered_board_mm=d['pcb']['thickness'],
                scope='Native editor display only. Production heights and tolerances are in parts.json and dimensions.json.')


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('step',type=Path)
    parser.add_argument('--publish',action='store_true')
    args=parser.parse_args()
    result=measure(args.step)
    result['native_sha256']=hashlib.sha256((HERE.parent/'HuangTag.eprj2').read_bytes()).hexdigest()
    result['step_sha256']=hashlib.sha256(args.step.read_bytes()).hexdigest()
    print('PASS',result)
    if args.publish:
        (HERE/'verification/model_fit.json').write_text(json.dumps(result,indent=2)+'\n','utf8')
