"""Huang-Tag: rounded shells, engraved face and print exports. All distances in mm."""
from __future__ import annotations
import json
import math
import zipfile
from collections import Counter

import numpy as np
from OCP.BRep import BRep_Tool
from OCP.BRepAlgoAPI import BRepAlgoAPI_Cut, BRepAlgoAPI_Fuse, BRepAlgoAPI_Common
from OCP.BRepBndLib import BRepBndLib
from OCP.BRepBuilderAPI import (BRepBuilderAPI_MakeWire, BRepBuilderAPI_MakeEdge,
    BRepBuilderAPI_MakeFace)
from OCP.BRepCheck import BRepCheck_Analyzer
from OCP.BRepFilletAPI import BRepFilletAPI_MakeFillet, BRepFilletAPI_MakeChamfer
from OCP.BRepGProp import BRepGProp
from OCP.BRepMesh import BRepMesh_IncrementalMesh
from OCP.BRepPrimAPI import BRepPrimAPI_MakeRevol, BRepPrimAPI_MakePrism, BRepPrimAPI_MakeCylinder, BRepPrimAPI_MakeCone
from OCP.Bnd import Bnd_Box
from OCP.GC import GC_MakeArcOfCircle
from OCP.GProp import GProp_GProps
from OCP.TopAbs import TopAbs_EDGE, TopAbs_FACE, TopAbs_REVERSED, TopAbs_SOLID
from OCP.TopExp import TopExp_Explorer
from OCP.TopLoc import TopLoc_Location
from OCP.TopoDS import TopoDS
from OCP.gp import gp_Ax1, gp_Ax2, gp_Dir, gp_Pnt, gp_Vec

# Exterior styling is independent of the registered inner cavity and electronics.
from slim_profile import CORNER, SPLIT, MARK, BASELINE, cavity, LOCK, E, D
ROLL_TOP = E["roll_front"]
ROLL_BASE = E["roll_rear"]
SEAM = E["seam_radius"]
CUT = MARK
BEVEL = .075
DIMPLE_DEPTH = MARK
BORE_FLARE = D["acoustics_piezo"]["neck_flare"]
# Same tangent arcs and visual proportions as the app's monogramPath and hardwareShell.
H_ARCS = [(-216,-232,56,180,90),(-168,-232,56,270,90),(-64,-120,48,180,-90),
          (64,-120,48,90,-90),(168,-232,56,180,90),(216,-232,56,270,90),
          (216,232,56,0,90),(168,232,56,90,90),(64,120,48,0,-90),
          (-64,120,48,270,-90),(-168,232,56,0,90),(-216,232,56,90,90)]


def require(condition, message):
    if not condition:
        raise ValueError(message)


def shapes(shape, kind):
    exp = TopExp_Explorer(shape, kind)
    while exp.More():
        yield exp.Current()
        exp.Next()


def bounds(shape):
    b = Bnd_Box()
    BRepBndLib.AddOptimal_s(shape, b, False, False)
    return b.Get()


def volume(shape):
    p = GProp_GProps()
    BRepGProp.VolumeProperties_s(shape, p)
    return p.Mass()


def boolean(a, b, op=BRepAlgoAPI_Cut):
    action = op(a, b)
    require(action.IsDone(), 'Boolean operation failed')
    action.SimplifyResult(True, True)
    return action.Shape()


def solid(shape, name):
    require(BRepCheck_Analyzer(shape).IsValid(), name + ' is an invalid BRep')
    bodies = list(shapes(shape, TopAbs_SOLID))
    require(len(bodies) == 1 and volume(shape) > 0, name + ' must be one solid')
    return bodies[0]


def cylinder(x, y, r, lo, hi, r_top=None):
    ax = gp_Ax2(gp_Pnt(x,y,lo),gp_Dir(0,0,1))
    if r_top is None:
        return BRepPrimAPI_MakeCylinder(ax,r,hi-lo).Shape()
    return BRepPrimAPI_MakeCone(ax,r,r_top,hi-lo).Shape()


def prism(sections, lo, hi):
    """Connect successive circular arcs (or single points) with tangent lines."""
    wire = BRepBuilderAPI_MakeWire()
    start = prev = None
    for seq in sections:
        pts = [gp_Pnt(x, y, lo) for x,y in seq]
        if start is None:
            start = pts[0]
        if prev is not None and prev.Distance(pts[0]) > 1.e-7:
            wire.Add(BRepBuilderAPI_MakeEdge(prev, pts[0]).Edge())
        if len(pts) == 3:
            wire.Add(BRepBuilderAPI_MakeEdge(GC_MakeArcOfCircle(*pts).Value()).Edge())
        prev = pts[-1]
    if prev.Distance(start) > 1.e-7:
        wire.Add(BRepBuilderAPI_MakeEdge(prev,start).Edge())
    require(wire.IsDone(), 'Disconnected profile')
    face = BRepBuilderAPI_MakeFace(wire.Wire()).Face()
    return BRepPrimAPI_MakePrism(face,gp_Vec(0,0,hi-lo)).Shape()


def rect(x, y, w, h, lo, hi, rot=0):
    cs, sn = math.cos(math.radians(rot)), math.sin(math.radians(rot))
    return prism([[(x+cs*u-sn*v, y+sn*u+cs*v)] for u,v in
                  [(-w/2,-h/2),(w/2,-h/2),(w/2,h/2),(-w/2,h/2)]],lo,hi)


def rounded(size, r, lo, hi):
    h = size/2-r
    return prism([[(x+r*math.cos(t),y+r*math.sin(t)) for t in
                   [math.pi*(i+j)/2 for j in (0,.5,1)]]
                  for i,(x,y) in enumerate([(h,h),(-h,h),(-h,-h),(h,-h)])],lo,hi)


def logo_points(side, count=2, offset=0.0):
    scale = side*.286/576
    for x,y,r,theta,sweep in H_ARCS:
        angles = np.radians(np.linspace(theta, theta+sweep, count+1))
        radius = r*scale + (offset if sweep>0 else -offset)
        yield [(x*scale+radius*math.cos(t),side*.055-y*scale-radius*math.sin(t)) for t in angles]


def soften(shape, z, amount, chamfer=False, near=None):
    # The edge builder automatically continues over every tangent member of a wire.
    for edge in shapes(shape, TopAbs_EDGE):
        x0,y0,z0,x1,y1,z1 = bounds(edge)
        if max(abs(z0-z),abs(z1-z)) > 1e-5:
            continue
        if near is not None and not near(x0,y0,x1,y1):
            continue
        mode = BRepFilletAPI_MakeChamfer if chamfer else BRepFilletAPI_MakeFillet
        result = mode(shape)
        result.Add(amount, TopoDS.Edge_s(edge))
        result.Build()
        require(result.IsDone(),f'Cannot finish edge at Z={z}')
        return result.Shape()
    raise ValueError(f'Edge missing at Z={z}')


def outer(side, split, face, roll, fdm):
    body = rounded(side, CORNER, min(face,split), max(face,split))
    if fdm:
        # A 45-degree start printed on the broad exterior face, tangent to the same roll.
        d = roll*(2-math.sqrt(2))
        body = soften(body,face,d,True)
        face += math.copysign(d,split-face)
    body = soften(body,face,roll)
    return soften(body,split,SEAM)


# Kinematics use the front-view frame. Viewed from the back, positive Z rotation
# looks clockwise. Only the back rotates, starting at -TURN and finishing at 0.
TURN = LOCK["turn_deg"]
CORNERS = LOCK["corners"]
STEM, BORE, HEAD, TRACK = (LOCK[k] for k in ("stem","bore","head","track"))
UNDER, SHELF, LUG_TOP, CEILING = (LOCK[k] for k in ("under","shelf","lug_top","ceiling"))
MOUTH, STOP = LOCK["mouth"], LOCK["stop"]  # degrees of one-sided angular clearance
TOE, SUPPORT, REST = (LOCK[k] for k in ("toe","support_z","rest_z"))
FLEX_TIP = LOCK["flex_tip"]


def point_at(r,angle):
    a = math.radians(angle)
    return (r*math.cos(a), r*math.sin(a))


def arc_sector(inner, outer, first, last, lo, hi):
    """A circular track about the battery cover rotation axis."""
    mid=(first+last)/2
    return prism([[point_at(outer,a) for a in (first,mid,last)],
                  [point_at(inner,a) for a in (last,mid,first)]],lo,hi)


def upright(points, start, end, angle=0):
    """Sweep a tangential/Z polygon along its local radial axis."""
    c,s=point_at(1.,angle)
    vertices=[gp_Pnt(c*start-s*t,s*start+c*t,z) for t,z in points]
    wire=BRepBuilderAPI_MakeWire()
    for a,b in zip(vertices,vertices[1:]+vertices[:1]):
        wire.Add(BRepBuilderAPI_MakeEdge(a,b).Edge())
    face=BRepBuilderAPI_MakeFace(wire.Wire()).Face()
    return BRepPrimAPI_MakePrism(face,gp_Vec((end-start)*c,(end-start)*s,0)).Shape()


def radial_section(points,first,last):
    # Each 45-degree lead-in leaves a short flat for the next extrusion.
    wire=BRepBuilderAPI_MakeWire()
    vs=[gp_Pnt(*point_at(r,first),z) for r,z in points]
    for u,v in zip(vs,vs[1:]+vs[:1]):
        wire.Add(BRepBuilderAPI_MakeEdge(u,v).Edge())
    face=BRepBuilderAPI_MakeFace(wire.Wire()).Face()
    return BRepPrimAPI_MakeRevol(face,gp_Ax1(gp_Pnt(0,0,0),gp_Dir(0,0,1)),
                                math.radians(last-first)).Shape()


def post(diag,half,floor):
    # The inner column is the rear PCB stop. A ramp on the leading face helps
    # draw the back against the seam even if the cover isn't seated fully.
    centre=diag+TURN/2
    a,b=centre-half,centre+half
    stem=arc_sector(TOE,STEM,a,b,floor-.06,LUG_TOP)
    foot=arc_sector(TOE,STEM-.66,a,b,LUG_TOP-.12,SUPPORT)
    r,s=LOCK["head_slope"]
    lug=radial_section([(STEM-.08,UNDER),(r,UNDER),(s,UNDER+s-r),
                         (HEAD,UNDER+s-r),(HEAD,LUG_TOP),(STEM-.08,LUG_TOP)],a,b)
    lead=upright([(-.60,UNDER-.4),(.2,UNDER-.4),(.2,UNDER+.36),(-.60,UNDER-.04)],
                  STEM-.26,19,b)
    lug=boolean(lug,lead)
    # Chamfer the outside top corner to guide axial entry.
    lug=soften(lug,LUG_TOP,.16,True,lambda x,y,X,Y:
               math.hypot(max(abs(x),abs(X)),max(abs(y),abs(Y)))>HEAD+.1)
    return boolean(boolean(stem,foot,BRepAlgoAPI_Fuse),lug,BRepAlgoAPI_Fuse)


def bayonet(upper,lower,floor):
    for diag,half in CORNERS:
        a=diag-TURN/2-half-MOUTH
        b=diag+TURN/2+half+STOP
        m=diag-TURN/2+half+MOUTH
        # Three cuts form a blind L groove. The wide lug keys the four corners.
        r,s=LOCK["lip_slope"]
        relief=radial_section([(STEM-1.01,SHELF),(r,SHELF),(s,SHELF+s-r),
                  (TRACK,SHELF+s-r),(TRACK,CEILING),(STEM-1.01,CEILING)],a,b)
        for tool in (arc_sector(STEM-1.01,BORE,a,b,SPLIT-.1,CEILING),
                     arc_sector(STEM-1.01,TRACK,a,m,SPLIT-.1,CEILING),
                     relief):
            upper=boolean(upper,tool)
        # Stationary PCB ledge above each bearing point. This is wholly outside
        # the soldered components and leaves the antenna end open.
        shoulder=arc_sector(TOE+.22,BORE+.29,diag-3.,diag+7.,REST,E["total_height"]-E["top_ceiling_thickness"]+.08)
        upper=boolean(upper,shoulder,BRepAlgoAPI_Fuse)
        # Fill narrow gaps between posts and side wall below the split.
        foot=arc_sector(TOE+.1,HEAD-.09,diag+TURN/2-half-.18,diag+TURN/2+half+.18,
                        floor-.04,SPLIT)
        lower=boolean(lower,foot,BRepAlgoAPI_Fuse)
        lower=boolean(lower,post(diag,half,floor),BRepAlgoAPI_Fuse)
    return upper,lower


def detents(upper,lower,floor):
    for side in (1,-1):
        # Two independent cantilevers. A trapezoidal tip is tapered for axial
        # insertion as well as for release. The relief behind it clears the coin.
        tongue=rect(0,side*14.02,2.8,.80,floor-.08,CEILING-.10)
        tip=prism([[(side*x,side*y)] for x,y in
                   [(-.82,14.36),(-.18,FLEX_TIP),(.18,FLEX_TIP),(.82,14.36)]],3.23,CEILING-.10)
        # +/-90 deg in this auxiliary frame means the tangential axis is +/-Y.
        taper=upright([(side*r,z) for r,z in
                       [(14.05,3.04),(14.90,3.89),(14.90,4.06),(14.05,4.91)]],-2,2)
        tip=boolean(tip,taper,BRepAlgoAPI_Common)
        tongue=boolean(tongue,tip,BRepAlgoAPI_Fuse)
        root=upright([(side*r,z) for r,z in [(13.36,floor-.06),(14.68,floor-.06),
                       (14.42,floor+.20),(13.62,floor+.20)]],-1.4,1.4)
        lower=boolean(lower,boolean(tongue,root,BRepAlgoAPI_Fuse),BRepAlgoAPI_Fuse)
        upper=boolean(upper,rect(side*1.15,side*14.35,6.5,.40,SPLIT-.10,4.72))
        # Release/lock pocket plus a lead-in recess at the insertion angle.
        for points in [[(-1.02,14.45),(-.30,14.88),(.30,14.88),(1.02,14.45)],
                       [(1.66,14.43),(2.16,14.81),(3.12,14.81),(3.62,14.43)]]:
            pocket=prism([[(side*x,side*y)] for x,y in points],SPLIT-.1,4.72)
            upper=boolean(upper,pocket)
    return upper,lower


def markings(upper,lower):
    # A triangle marks insertion, the two straight ticks line up at full lock.
    upper=boolean(upper,upright([(-3.35,3.55),(-2.73,2.74),(-2.11,3.55)],15.43,17,-90))
    upper=boolean(upper,rect(0,-15.67,.52,.50,2.72,3.69))
    lower=boolean(lower,rect(0,-15.67,.52,.50,1.38,2.29))
    # Recessed thumb grooves and clockwise arrow, visible on the rear only.
    for side in (-1,1):
        for x,extent in [(10.0,2.4),(11.45,3.25),(12.9,2.4)]:
            lower=boolean(lower,rect(side*x,0,.64,2*extent,-.1,.10))
    lower=boolean(lower,arc_sector(11.65,12.26,70,102,-.1,.10))
    arrow=prism([[(-2.12,12.78)],[(-4.53,11.15)],[(-1.75,10.70)]],-.1,.10)
    lower=boolean(lower,arrow)
    return upper,lower


def make_pair(dim, fdm=False):
    e,p,b,a = (dim[n] for n in ('enclosure','pcb','battery_cr2032','acoustics_piezo'))
    s,z = e['outer_size_xy'],e['total_height']
    inner,ir = cavity(e,p)
    floor=e['bottom_floor_thickness']
    roof=a['z_chamber_top']
    lower=outer(s,SPLIT,0,ROLL_BASE,fdm)
    lower=boolean(lower,rounded(e["rear_cavity_size"],e["rear_cavity_radius"],floor,SPLIT+.1))
    upper=outer(s,SPLIT,z,ROLL_TOP,fdm)
    upper=boolean(upper,rounded(inner,ir,SPLIT-.1,roof))
    for k in p['keying_notches']:
        upper=boolean(upper,cylinder(k['shell_rib_x'],k['y'],k['shell_rib_radius'],
                                    3.06,roof+.08),BRepAlgoAPI_Fuse)
    # Front supports behind the clip wings bear load even with the back removed.
    for sign in (-1,1):
        rail=rect(sign*p["rail_x"],p["rail_y"],p["rail_width"],p["rail_length"],REST,roof+.06)
        upper=boolean(upper,rail,BRepAlgoAPI_Fuse)
    upper,lower=bayonet(upper,lower,floor)
    upper,lower=detents(upper,lower,floor)
    upper,lower=markings(upper,lower)
    # The disc seat stays registered to the PCB while the air volume shrinks.
    x,y = a['center_x'],a['center_y']
    seat = a['z_piezo_top']
    rim = cylinder(x,y,a['ring_outer_diameter']/2,a['z_rim_bottom'],roof)
    rim = boolean(rim,cylinder(x,y,a['chamber_diameter']/2,seat-.1,roof+.2))
    pocket = a['pocket_diameter']/2
    rim = boolean(rim,cylinder(x,y,pocket,a['z_rim_bottom']-.1,seat))
    angle = a['wire_slot_angle_deg']
    slot = rect(x+pocket*math.cos(math.radians(angle)),y+pocket*math.sin(math.radians(angle)),
                3.,a['wire_slot_width'],a['z_rim_bottom']-.1,seat,angle)
    upper = boolean(upper,boolean(rim,slot),BRepAlgoAPI_Fuse)
    port_y,r = a['port_center_y'],a['sound_port_diameter']/2
    require(math.hypot(x,port_y-y)+r+.5<a['chamber_diameter']/2,'Sound port blocked')
    upper = boolean(upper,cylinder(0,port_y,r,roof-.2,z+.1))
    upper = boolean(upper,cylinder(0,port_y,r,z-BORE_FLARE,z+.1,r+BORE_FLARE+.1))
    # Shallow blind registration dot only. There is no LED in R1.2C.
    upper = boolean(upper,cylinder(0,.34*s,.013*s-DIMPLE_DEPTH,z-DIMPLE_DEPTH,z+.05,.013*s+.05))
    upper = boolean(upper,prism(logo_points(s),z-CUT,z+.2))
    upper = soften(upper,z,BEVEL,True,
                   lambda x0,y0,x1,y1: max(abs(x0),abs(y0),abs(x1),abs(y1))<s*.22)
    return solid(lower,'Base'),solid(upper,'Cover')


def pcb_shape(p):
    board = rounded(p['size_xy'],p['corner_radius'],p['z_bottom'],p['z_top'])
    for n in p['keying_notches']:
        board = boolean(board,cylinder(n['x'],n['y'],n['pcb_notch_radius'],p['z_bottom']-.1,p['z_top']+.1))
    return board



def indexed_mesh(shape):
    """Discretize the same CAD faces as the STEP. Weld coincident OCC patch boundaries."""
    BRepMesh_IncrementalMesh(shape,.004,False,.056,False)
    points,indices = [],[]
    for f in shapes(shape,TopAbs_FACE):
        loc = TopLoc_Location()
        data = BRep_Tool.Triangulation_s(TopoDS.Face_s(f),loc)
        tr = loc.Transformation()
        offset = len(points)-1
        points.extend(data.Node(i).Transformed(tr).Coord() for i in range(1,data.NbNodes()+1))
        for i in range(1,data.NbTriangles()+1):
            ix = data.Triangle(i).Get()
            if f.Orientation()==TopAbs_REVERSED:
                ix=ix[::-1]
            indices.append([v+offset for v in ix])
    vertices,merge=np.unique(np.round(points,6),axis=0,return_inverse=True)
    faces=merge.reshape(-1)[np.asarray(indices)]
    return vertices, faces


def write_stl(path, mesh):
    vertices,faces = mesh
    triangles=vertices[faces].astype('<f4')
    normals=np.cross(triangles[:,1]-triangles[:,0],triangles[:,2]-triangles[:,0])
    lengths=np.linalg.norm(normals,axis=1)
    require(np.min(lengths)>1e-9,'Degenerate STL facet')
    record = np.zeros(len(faces),dtype=[('normal','<f4',3),('vertices','<f4',(3,3)),('attr','<u2')])
    record['normal']=normals/lengths[:,None]
    record['vertices']=triangles
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_bytes(b'Huang-Tag  |  millimetres  |  print coordinates'.ljust(80,b'\0')+
                     len(faces).to_bytes(4,'little')+record.tobytes())
    # Check the saved 32-bit coordinates independently of CAD vertex identities.
    tris=np.frombuffer(path.read_bytes(),dtype=record.dtype,offset=84)['vertices'].astype(float)
    points,ids=np.unique(tris.reshape(-1,3), axis=0,return_inverse=True)
    f=ids.reshape(-1,3)
    edges=Counter((a,b) for t in f for a,b in zip(t,t[[1,2,0]]))
    unpaired=sum((b,a) not in edges for a,b in edges)
    repeated=sum(n!=1 for n in edges.values())
    vol=np.einsum('ij,ij->',tris[:,0],np.cross(tris[:,1],tris[:,2]))/6.
    require(unpaired==0 and repeated==0 and vol>0, f'{path.name} open={unpaired}, duplicate={repeated}, volume={vol}')
    return dict(triangles=len(tris),volume_mm3=round(float(vol),3),naked_edges=unpaired,
                non_manifold_edges=repeated,height_mm=round(float(np.ptp(points[:,2])),3))


def write_plate(path, meshes):
    """Portable 3MF Core package. Two parts, millimetres, the broadest faces at Z=0."""
    model=['<?xml version="1.0" encoding="UTF-8"?>',
           '<model unit="millimeter" xml:lang="en-US" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02">',
           '<metadata name="Title">Huang-Tag FDM</metadata><resources>']
    for i,(v,f) in enumerate(meshes):
        model.append('<object id="%d" type="model" name="%s"><mesh><vertices>'%(i+1,['Base','Cover'][i]))
        model.extend('<vertex x="%.6f" y="%.6f" z="%.6f"/>'%tuple(p) for p in v)
        model.append('</vertices><triangles>')
        model.extend('<triangle v1="%d" v2="%d" v3="%d"/>'%tuple(t) for t in f)
        model.append('</triangles></mesh></object>')
    model.extend(['</resources><build>',
                  '<item objectid="1" transform="1 0 0 0 1 0 0 0 1 20 20 0"/>',
                  '<item objectid="2" transform="1 0 0 0 1 0 0 0 1 58 20 0"/>','</build></model>'])
    with zipfile.ZipFile(path,'w',zipfile.ZIP_DEFLATED) as dest:
        dest.writestr('[Content_Types].xml','<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/></Types>')
        dest.writestr('_rels/.rels','<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="plate" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel" Target="/3D/3dmodel.model"/></Relationships>')
        dest.writestr('3D/3dmodel.model','\n'.join(model))


def write_step(path, pair):
    from OCP.XCAFDoc import XCAFDoc_DocumentTool, XCAFDoc_ColorType
    from OCP.TDocStd import TDocStd_Document
    from OCP.TCollection import TCollection_ExtendedString
    from OCP.TDataStd import TDataStd_Name
    from OCP.Quantity import Quantity_Color, Quantity_TOC_RGB
    from OCP.STEPCAFControl import STEPCAFControl_Writer
    from OCP.STEPControl import STEPControl_AsIs, STEPControl_Reader
    doc=TDocStd_Document(TCollection_ExtendedString('MDTV-XCAF'))
    shape_tool=XCAFDoc_DocumentTool.ShapeTool_s(doc.Main())
    colors=XCAFDoc_DocumentTool.ColorTool_s(doc.Main())
    for i,part in enumerate(pair):
        label=shape_tool.AddShape(part,False)
        TDataStd_Name.Set_s(label,TCollection_ExtendedString(['Huang-Tag  |  Base','Huang-Tag  |  Cover'][i]))
        col=Quantity_Color(*[(.47,.53,.65),(.71,.79,.93)][i],Quantity_TOC_RGB)
        colors.SetColor(label,col,XCAFDoc_ColorType.XCAFDoc_ColorGen)
    writer=STEPCAFControl_Writer()
    writer.SetColorMode(True)
    writer.SetNameMode(True)
    require(writer.Transfer(doc,STEPControl_AsIs), 'STEP transfer')
    require(writer.Write(str(path)).name=='IFSelect_RetDone','STEP write')
    # OCC writes spaces after wrapped entities. Keep the STEP text reviewable.
    path.write_bytes(b'\n'.join(row.rstrip() for row in path.read_bytes().splitlines())+b'\n')
    reader=STEPControl_Reader()
    require(reader.ReadFile(str(path)).name=='IFSelect_RetDone','STEP readback')
    reader.TransferRoots()
    back=reader.OneShape()
    require(len(list(shapes(back,TopAbs_SOLID)))==2 and BRepCheck_Analyzer(back).IsValid(),'STEP solid validation')
    require(abs(volume(back)-sum(volume(q) for q in pair))<.002,'STEP volume drift')


def verify_assembly(d,pair,fdm):
    """Test the actual 3D solids, including components that sit beside the rounded shoulder."""
    lo,up=pair
    e,b,p,a=(d[n] for n in ['enclosure','battery_cr2032','pcb','acoustics_piezo'])
    from OCP.BRepExtrema import BRepExtrema_DistShapeShape
    def gap(A,B):
        probe=BRepExtrema_DistShapeShape(A,B)
        require(probe.IsDone(),'Distance evaluation failed')
        return round(probe.Value(),5)
    def no_overlap(label,A,B):
        require(volume(boolean(A,B,BRepAlgoAPI_Common)) < 1e-7, 'Clash: '+label)
    no_overlap('halves',lo,up)
    board=pcb_shape(p)
    no_overlap('PCB/base',lo,board)
    no_overlap('PCB/cover',up,board)
    r=a['disc_diameter_max']/2  # 15.10 mm maximum supplied diameter
    disc=cylinder(a['center_x'],a['center_y'],r,a['z_piezo_bottom'],a['z_piezo_top'])
    no_overlap('PZ1/cover',up,disc)
    no_overlap('PZ1/base',lo,disc)
    x,y=b['center_x'],b['center_y']
    coin=cylinder(x,y,b['diameter']/2,p['z_bottom']-b['thickness'],p['z_bottom'])
    no_overlap('CR2032',lo,coin)
    # Conservative box around the clip crossbar, including the side tabs.
    clip=rect(x,y,b['clip_pad_span_x']+b['clip_pad_width'],b['clip_pad_height']+.8,
              p['z_bottom']-b['clip_total_height']-b['solder_z'],p['z_bottom'])
    no_overlap('BT1',lo,clip)
    clip_gap=gap(clip,lo)
    require(clip_gap >= .14999, 'Clip reserve')
    require(abs(p['z_bottom']-SUPPORT-.06)<1e-6 and abs(REST-p['z_top']-.06)<1e-6,
            'Incorrect board capture')
    # Outermost arc at the wide entrance is the thinnest point in the track wall.
    x0,y0=point_at(TRACK,45-TURN/2-max(h for _,h in CORNERS)-MOUTH)
    origin=e['outer_size_xy']/2-CORNER
    web=CORNER-math.hypot(x0-origin,y0-origin)
    require(web>=.80, 'Insufficient material over the locking groove')
    gaps={}
    gap_to_plane={}
    # Allow the board to move to either stop, including the finished PCB thickness limit.
    cage=REST-SUPPORT
    max_board=p['thickness']+p['thickness_tolerance']
    min_clearance=SUPPORT-e['bottom_floor_thickness']-b['clip_total_height']-b['solder_z']
    require(cage>max_board and min_clearance>0,'Manufacturing stack')
    require(abs(p['thickness']+p['z_bottom']-p['z_top'])<1e-7,'PCB material')
    require(abs(a['z_piezo_top']-a['z_piezo_bottom']-a['disc_thickness'])<1e-7,'Piezo')
    require(abs(a['z_chamber_top']-a['z_piezo_top']-a['chamber_height'])<1e-7,'Cavity')
    for name,c in d['components_top'].items():
        w,h=c.get('check_xy',(c['w'],c['h']))
        item=rect(c['x'],c['y'],w,h,p['z_top'],p['z_top']+c['z_height']+p['top_solder_allowance'],c['rotation_deg'])
        no_overlap(name,disc,item)
        no_overlap(name,up,item)
        no_overlap(name,lo,item)
        gaps[name]=min(gap(up,item),gap(lo,item))
        gap_to_plane[name]=round(a['z_chamber_top']-p['z_top']-c['z_height']-p['top_solder_allowance'],4)
    require(min(gaps.values())>0,'Lid touches component')
    require(abs(e['total_height']-a['z_chamber_top']-e['top_ceiling_thickness'])<1e-6,'Chamber changed')
    require(min(e['top_ceiling_thickness']-CUT,e['top_ceiling_thickness']-DIMPLE_DEPTH)>=.49999,'Thin face')
    a0,a1=LOCK['head_slope']
    b0,b1=LOCK['lip_slope']
    play=min(UNDER+min(max(0,t-a0),a1-a0)-SHELF-min(max(0,t-b0),b1-b0)
             for t in [BORE,b0,a1,HEAD])
    ledge=max(a0-STEM,HEAD-a1,b0-BORE,TRACK-b1)
    require(ledge<=.221,'FDM ledge')
    require(0 < play <= .14 and HEAD-BORE>.5,'Retainer engagement')
    return dict(solid_clashes=0, lock='clockwise from rear', turn_deg=TURN,
                lug_count=len(CORNERS), detent_count=2, split_height_mm=SPLIT,
                axial_play_mm=round(play,3), lock_flat_overhang_mm=round(ledge,3), radial_capture_mm=round(HEAD-BORE,3),
                outside_mm=[e['outer_size_xy']]*2+[e['total_height']],
                corner_radius_mm=CORNER, shoulder_radius_mm=[ROLL_BASE,ROLL_TOP],
                port_center_mm=[0,a['port_center_y']], port_diameter_mm=a['sound_port_diameter'],
                engraved_H_remaining_mm=round(e['top_ceiling_thickness']-CUT,3),
                nominal_BT1_gap_mm=round(p['z_bottom']-e['bottom_floor_thickness']-b['clip_nominal'],4), max_clip_plus_solder_gap_mm=clip_gap, cell_gap_mm=gap(coin,lo),
                groove_outer_web_mm=round(web,4), wall_mm=e['wall_thickness'],
                floor_mm=e['bottom_floor_thickness'], ceiling_mm=e['top_ceiling_thickness'],
                chamber_height_mm=a['chamber_height'],
                pcb_z_mm=[p['z_bottom'],p['z_top']],
                speaker_max_radius_gap_mm=round(a['pocket_diameter']/2-r,3),
                lid_to_pcb_mm=gap(up,board), rear_to_pcb_mm=gap(lo,board),
                board_capture_mm=round(cage,4), capture_at_max_board_mm=round(cage-max_board,4),
                clip_at_rear_stop_mm=round(min_clearance,4),
                top_solder_allowance_mm=p['top_solder_allowance'], ceiling_gaps_mm=gap_to_plane,
                component_gaps_mm=gaps)


def export_shells(d,out):
    report={}
    for use_fdm in (False,True):
        pair=make_pair(d,use_fdm)
        target=out/'FDM' if use_fdm else out
        target.mkdir(parents=True,exist_ok=True)
        label='FDM' if use_fdm else 'smooth'
        report[label]=verify_assembly(d,pair,use_fdm)
        if not use_fdm:
            write_step(target/'HuangTag.step',pair)
        meshes=[]
        for part,shape in zip(('bottom','top'),pair):
            v,f=indexed_mesh(shape)
            if part=='top':
                v[:,1]*=-1
                v[:,2]=d['enclosure']['total_height']-v[:,2]
            meshes.append((v,f))
            stats=write_stl(target/('huang_tag_'+part+'_shell.stl'),(v,f))
            require(abs(stats['volume_mm3']/volume(shape)-1)<.001,'STL volume drift')
            report[label][part]=stats
        total = round(sum(report[label][k]['volume_mm3'] for k in ('bottom','top')),3)
        report[label]['material_saving_percent']={h:round(100*(1-total/v[label]),3)
                for h,v in d['previous_shell_mm3'].items()}
        report[label].update(shell_volume_mm3=total, previous_shell_volume_mm3=BASELINE[label],
                             shell_material_saved_percent=round(100*(1-total/BASELINE[label]),2))
        if use_fdm:
            write_plate(out.parent/'HuangTag_print.3mf',meshes)
    (out/'fit_report.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
    return report

