"""R1.2C PZ1 swept fit envelope. Millimetres from PCB top, XY local to the disc.
The FUET drawing controls the plate and materials, not the preformed lead paths.
Reject or rework samples outside the documented insulation and joint envelopes.
"""
from pathlib import Path
import math
import json
from OCP.BRepPrimAPI import BRepPrimAPI_MakeCylinder, BRepPrimAPI_MakeSphere
from OCP.BRepAlgoAPI import BRepAlgoAPI_Fuse, BRepAlgoAPI_Common
from OCP.BRepExtrema import BRepExtrema_DistShapeShape
from OCP.BRepCheck import BRepCheck_Analyzer
from OCP.BRepBuilderAPI import BRepBuilderAPI_Transform
from OCP.gp import gp_Pnt, gp_Ax2, gp_Dir, gp_Trsf, gp_Vec
from OCP.XCAFDoc import XCAFDoc_DocumentTool, XCAFDoc_ColorType
from OCP.TDocStd import TDocStd_Document
from OCP.TCollection import TCollection_ExtendedString
from OCP.TDataStd import TDataStd_Name
from OCP.Quantity import Quantity_Color, Quantity_TOC_RGB
from OCP.STEPCAFControl import STEPCAFControl_Writer
from OCP.STEPControl import STEPControl_AsIs
from shell_model import boolean, volume, bounds, require, rect
from verify_prints import step

OUT = Path(__file__).resolve().parents[1] / 'output'
d = json.loads((Path(__file__).with_name('dimensions.json')).read_bytes())
a = d['acoustics_piezo']
X,Y = a['center_x'],a['center_y']
Z = d['pcb']['z_top']
seat = a['z_piezo_top'] - Z
brass = seat - a['brass_thickness_max']
ceramic = seat - a['plate_thickness_max']
r = a['lead_od_accept_max']/2
pcb_stop = d['enclosure']['lock']['rest_z']-Z
gold = (.96,.59,.105)
white = (.97,.93,.84)
tin = (.72,.73,.76)


def slot(u,v,z):
    t = math.radians(a['wire_slot_angle_deg'])
    return (u*math.cos(t)-v*math.sin(t),u*math.sin(t)+v*math.cos(t),z)


def xy(x,y,z):
    return x-X,y-Y,z


def joint(key):
    p=d['components_top']['PZ_PAD_'+key]
    return xy(p['x'],p['y'],.305)


def lead_paths():
    # Keep both disc joints on the same radial line as drawn in the data
    # sheet. Form the wires in the slot before trimming the free ends.
    # Red exits above the negative solder joint in plan view. The return
    # passes above R1 and terminates between Q1 and D1.
    def terminal(radius):
        t = math.radians(-8)
        return slot(radius*math.cos(t),radius*math.sin(t),.445)
    return [
        [terminal(4.10),slot(6.70,.62,.445),slot(8.60,.62,.445),
         xy(6.97,.45,.465),xy(7.23,.94,.465),joint('POS')],
        [terminal(6.90),slot(7.50,-.35,.445),slot(8.46,-.20,.445),
         xy(7.38,-.50,.60),xy(7.88,-.28,.965),xy(8.28,-.38,1.03),
         xy(8.67,-.88,1.015),xy(8.83,-1.62,.93),xy(8.87,-3.15,.84),
         xy(8.87,-4.46,.65),xy(9.15,-5.01,.435),joint('NEG')]
    ]


def cylinder(p,q,radius):
    axis=gp_Ax2(gp_Pnt(*p),gp_Dir(*(b-a for a,b in zip(p,q))))
    return BRepPrimAPI_MakeCylinder(axis,radius,math.dist(p,q)).Shape()


def move(shape,x,y,z):
    t=gp_Trsf()
    t.SetTranslation(gp_Vec(x,y,z))
    return BRepBuilderAPI_Transform(shape,t,True).Shape()


def distance(a,b):
    v=BRepExtrema_DistShapeShape(a,b)
    require(v.IsDone(),'Distance solver')
    return v.Value()


def run():
    doc=TDocStd_Document(TCollection_ExtendedString('MDTV-XCAF'))
    shapes=XCAFDoc_DocumentTool.ShapeTool_s(doc.Main())
    colors=XCAFDoc_DocumentTool.ColorTool_s(doc.Main())
    def add(name,shape,col):
        require(BRepCheck_Analyzer(shape).IsValid(),name)
        tag=shapes.AddShape(shape,False)
        TDataStd_Name.Set_s(tag,TCollection_ExtendedString(name))
        c=Quantity_Color(*col,Quantity_TOC_RGB)
        colors.SetColor(tag,c,XCAFDoc_ColorType.XCAFDoc_ColorGen)
        colors.SetColor(tag,c,XCAFDoc_ColorType.XCAFDoc_ColorSurf)
        return shape

    plate=add('PZ1 FUET brass (upper limit)',cylinder((0,0,brass),(0,0,seat),a['disc_diameter_max']/2),gold)
    disc=add('PZ1 Ceramic / silver',cylinder((0,0,ceramic),(0,0,brass),a['ceramic_diameter_max']/2),white)
    # The 0.6 mm coaxiality figure is treated as a full radial offset.
    # Test the union of possible ceramic positions and the minimum contact
    # area independently of the centred reference STEP.
    offset=a['ceramic_offset_max']
    outside=a['ceramic_diameter_max']/2 + offset
    inside=a['ceramic_diameter_min']/2 - offset
    envelope=cylinder((0,0,ceramic),(0,0,brass),outside)
    seating=a['seating_error_allowance']
    case=move(step('HuangTag.step'),-X,-Y,-Z)
    report=dict(lcsc=a['lcsc'],part=a['part_number'],units='mm',lead_limit_diameter=2*r,
                plate_max=seat-ceramic, PCB_front_stop=round(pcb_stop,4),leads={},
                ceramic_max_sweep_radius=outside, seating_error=seating,
                assumptions='Envelope for acceptance, not measured wires. No wire insulation OD or joint height guaranteed by FUET drawing.')
    polarities=[]
    for i,coords in enumerate(lead_paths()):
        name=['PZ+','PZ-'][i]
        x,y,z=coords[0]
        bottom=ceramic-a['lead_extension_below_ceramic_max'] if i==0 else .15
        top=ceramic if i==0 else brass
        sr=a['lead_solder_radius_max']
        radial=math.hypot(x,y)
        reserve=(inside-radial-sr if i==0 else
                 min(radial-sr-outside,a['disc_diameter_min']/2-radial-sr))
        require(reserve>0,name+' solder exceeds contact at allowed eccentricity')
        solder=cylinder((x,y,bottom),(x,y,top),sr)
        x,y,z=coords[-1]
        end=cylinder((x,y,.0),(x,y,.485),.40)
        add(name+' disc solder limit',solder,tin)
        add(name+' PCB solder',end,tin)
        require(distance(solder,[disc,plate][i]) < 1e-6,name+' wrong terminal')
        require(distance(solder,[plate,disc][i]) > 0,name+' shorts other terminal')
        outer=[]
        for j,(p,q) in enumerate(zip(coords,coords[1:])):
            narrow=j==0 or j==len(coords)-2
            rad=a['lead_exposed_radius'] if narrow else r
            item=cylinder(p,q,rad)
            if j:
                ball=BRepPrimAPI_MakeSphere(gp_Pnt(*p),r).Shape()
                outer.append(ball)
            outer.append(item)
        # Keep each wire as one solid. An insulation envelope conservatively
        # encloses the conductor all the way to each stripped end.
        cable=outer[0]
        for sec in outer[1:]:
            cable=boolean(cable,sec,BRepAlgoAPI_Fuse)
        add(name+' formed lead',cable,[(.91,.033,.028),(.045,.047,.060)][i])
        require(distance(cable,solder)<1e-6 and distance(cable,end)<1e-6,name+' open')
        polarities.append((solder,cable,end))
        shell_gap=min(distance(obj,case) for obj in polarities[-1])
        plate_gap=min(distance(cable,obj) for obj in [plate,envelope])-seating
        board_gap=min(bounds(cable)[2],bottom)-pcb_stop
        print(name,'shell / plate / board',shell_gap,plate_gap,board_gap)
        require(min(shell_gap,plate_gap,board_gap)>0,name+' insulation gap')
        clear={}
        for ref,p in d['components_top'].items():
            if ref.startswith('PZ_PAD_'):
                continue
            w,h=p.get('check_xy',(p['w'],p['h']))
            zones=[rect(p['x']-X,p['y']-Y,w,h,0,p['z_height']+d['pcb']['top_solder_allowance']+pcb_stop,p['rotation_deg'])]
            if 'terminal_envelope' in p:
                w,h,t=p['terminal_envelope']
                zones.append(rect(p['x']-X,p['y']-Y,w,h,0,t+pcb_stop,p['rotation_deg']))
            clearance=min(distance(obj,z) for z in zones for obj in polarities[-1])
            require(clearance>0,name+' touches '+ref)
            clear[ref]=round(clearance,5)
        closest=min(clear,key=clear.get)
        print(name,closest,clear[closest])
        report['leads'][name]={'formed_length':round(sum(math.dist(p,q) for p,q in zip(coords,coords[1:])),4),
                               'joint_radial_reserve':round(reserve,5),
                               'to_shell':round(shell_gap,5),'to_disc_except_solder':round(plate_gap,5),
                               'to_pcb_at_stop_except_solder':round(board_gap,5),
                               'to_components_at_stop':clear,
                               'path_board_xy_z_above_board':[[round(x+X,5),round(y+Y,5),z] for x,y,z in coords]}
    between=min(distance(p,q) for p in polarities[0] for q in polarities[1])
    require(between>0,'Leads cross')
    report['between_leads']=round(between,5)
    sw=STEPCAFControl_Writer()
    sw.SetColorMode(True)
    sw.SetNameMode(True)
    require(sw.Transfer(doc,STEPControl_AsIs),'STEP export')
    target=OUT/'HuangTag_PZ1_D15_Wired.step'
    require(sw.Write(str(target)).name=='IFSelect_RetDone','STEP write')
    # Match the shell writer: normalize OCC's line wrapping, then read the result.
    target.write_bytes(b'\n'.join(row.rstrip() for row in target.read_bytes().splitlines())+b'\n')
    require(BRepCheck_Analyzer(step(target.name)).IsValid(),'PZ1 STEP readback')
    (OUT/'piezo_fit.json').write_text(json.dumps(report,indent=2)+'\n','utf8')
    print('PASS',report['part'], 'lead separation',round(between,4))

if __name__=='__main__':
    run()
