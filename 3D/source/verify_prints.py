"""Read saved files back. Optional OpenSCAD STLs can be compared with --scad-dir."""
from pathlib import Path
from zipfile import ZipFile
import argparse
import json
import numpy as np
import trimesh
from OCP.BRepBuilderAPI import BRepBuilderAPI_Transform
from OCP.STEPControl import STEPControl_Reader
from OCP.gp import gp_Trsf, gp_Vec
from shell_model import (SPLIT, SUPPORT, require, BRepCheck_Analyzer, TopAbs_SOLID, shapes,
                         boolean, BRepAlgoAPI_Common, volume, bounds)

ROOT=Path(__file__).resolve().parent
OUT=ROOT.parent/'output'


def step(name):
    reader=STEPControl_Reader()
    require(reader.ReadFile(str(OUT/name)).name=='IFSelect_RetDone',name)
    reader.TransferRoots()
    result=reader.OneShape()
    require(BRepCheck_Analyzer(result).IsValid(),name+' invalid')
    return result


def same(x,y,msg,tol=.0001):
    if np.shape(x)!=np.shape(y) or not np.allclose(x,y,atol=tol,rtol=0):
        raise ValueError(msg+' mismatch: '+str(x)[:96]+' vs '+str(y)[:96])


def stl(folder,what,top):
    model=trimesh.load_mesh(folder/f'huang_tag_{what}_shell.stl')
    require(model.is_volume and model.is_winding_consistent and model.body_count==1,
            f'{what}: open or disjoint mesh')
    require(model.euler_number==(0 if top else 2), what+' unexpected tunnel or hole')
    same(model.bounds, [[-16.6,-16.6,0],[16.6,16.6,9-SPLIT if top else SUPPORT]],what+' bounds')
    if top:
        # Shoot vertical rays through the actual face-down STL. Confirm that only the
        # sound port is through. Use a small XY bias to avoid edge/vertex coincidences.
        for name,x,y,front,inside in [
            ('mark over chamber',.041,1.,.20,.8),
            ('mark over seat',.041,1.81,.20,2.2),
            ('dot',.024,11.30,.14,.8),('flat',-5.84,-4.20,0,.8),
            ('port',.012,-8.433,None,None),('port edge',1.12,-8.433,0,.8)]:
            hits=model.ray.intersects_location([[x,-y,-1]],[[0,0,1]])[0]
            if front is None:
                require(not len(hits),'Obstructed sound port')
            else:
                same(sorted(hits[:,2]),[front,inside],name+' cap')
    return model


def main():
    p=argparse.ArgumentParser()
    p.add_argument('--scad-dir',type=Path)
    args=p.parse_args()
    d=json.loads((ROOT/'dimensions.json').read_bytes())
    pz=d['acoustics_piezo']
    case=step('HuangTag.step')
    bodies=list(shapes(case,TopAbs_SOLID))
    require(len(bodies)==2,'Expected two STEP bodies')
    same(bounds(case),[-16.6,-16.6,0,16.6,16.6,9],'STEP envelope')
    same(volume(boolean(*bodies,BRepAlgoAPI_Common)),0,'STEP halves overlap')
    piezo=step('HuangTag_PZ1_D15_Wired.step')
    tr=gp_Trsf()
    tr.SetTranslation(gp_Vec(pz['center_x'],pz['center_y'],d['pcb']['z_top']))
    wired=BRepBuilderAPI_Transform(piezo,tr,True).Shape()
    same(volume(boolean(case,wired,BRepAlgoAPI_Common)),0,'Lid clashes with PZ1 or its wires')
    print('PASS two STEP solids, PZ1 and leads')
    data={}
    for key,folder in [('smooth',OUT),('FDM',OUT/'FDM')]:
        pair=[stl(folder,'bottom',False),stl(folder,'top',True)]
        data[key]=pair
        print('PASS',key, 'STL, single solids, winding, dimensions, blind H and dot, open port')
    same(sum(obj.volume for obj in data['smooth']),volume(case),'STEP vs mesh volume',.35)
    plate=OUT.parent/'HuangTag_print.3mf'
    with ZipFile(plate) as f:
        require(f.testzip() is None,'3MF archive invalid')
    scene=trimesh.load_scene(plate)
    same(scene.bounds,[[3.4,3.4,0],[74.6,36.6,9-SPLIT]],'plate bounds')
    require(len(scene.geometry)==2,'3MF object count')
    for name,ref in zip(['Base','Cover'],data['FDM']):
        m=scene.geometry[name]
        require(m.is_volume and m.body_count==1,name+' 3MF invalid')
        same(m.triangles,ref.triangles,name+' 3MF/STL vertices',.000002)
    print('PASS 3MF two parts, 4.8 mm separation, all triangles match FDM STLs')
    if (OUT/'HuangTag.glb').is_file():
        scene=trimesh.load_scene(OUT/'HuangTag.glb')
        same(1000*scene.extents,[33.2,33.2,9],'GLB size')
        require(set(scene.geometry)=={'Base','Cover','Mark','Dot','Chamfer'},'GLB parts')
        same(sum(len(m.faces) for m in scene.geometry.values()),sum(len(m.faces) for m in data['smooth']),'GLB face count')
        print('PASS GLB scale and all five material groups')
    if args.scad_dir:
        for name,targets in [('bottom',data['smooth'][:1]),('top',data['smooth'][1:]),
                             ('print_plate_fdm',data['FDM']),('assembled',data['smooth'])]:
            obj=trimesh.load_mesh(args.scad_dir/(name+'.stl'))
            require(obj.is_volume,'SCAD '+name)
            same(obj.volume,sum(m.volume for m in targets),'SCAD volume '+name,.5)
            print('PASS OpenSCAD',name, 'volume',round(obj.volume,3))


if __name__=='__main__':
    main()
