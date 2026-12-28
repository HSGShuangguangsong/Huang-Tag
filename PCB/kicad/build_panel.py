"""Huang-Tag R1.2C / 2x2 customer panel for standard SMT.

All units come from the verified single-board manufacturing archive. Only
the profile and the tooling are new. No negative copper overlays or SR blocks.
Run with --build to generate, without arguments to audit published files.
"""
import argparse
import csv
import hashlib
import json
import math
import re
from collections import Counter, defaultdict
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

from shapely import affinity
from shapely.geometry import Polygon, Point, box, LineString
from shapely.ops import linemerge, unary_union
from generate_kicad_and_jlcpcb import Board, dimensions, check, HERE, OUT, WORK
import verify_fabrication as vf

DEST=OUT/'Panel_2x2'
SINGLE=OUT/'HuangTag_Gerber.zip'
PANEL='HuangTag_2x2_Gerber.zip'
BOM='BOM_2x2_Top.csv'
CPL='CPL_2x2_Top.csv'
PREVIEW='panel_preview.png'
REPORT=HERE/'verification/panel.json'

def sha(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()

def mm(v):
    return round(v*1000000)

def pos(x,y):
    return f'X{mm(x)}Y{mm(y)}'

def site_centres(d):
    s=d['smt_panel']
    length=s['outer_xy']
    ux=s['rail']+s['routing_gap']+d['pcb']['size_xy']/2
    check(s['array']==[2,2] and s['orientation_deg']==0,'2 x 2, no rotations')
    check(4*ux-2*s['rail']+s['central_web']==length==80,'Array extents')
    return [(x,y) for y in (ux,length-ux) for x in (ux,length-ux)]

def perforations(d):
    s=d['smt_panel']
    n=s['stamp_count_per_tab']
    return [(k*d['pcb']['size_xy']/2,k*s['tab_y_abs']+(j-(n-1)/2)*s['stamp_pitch'])
            for k in (-1,1) for j in range(n)]

def profile(d):
    """Two closed milled windows per cell. Tabs are on opposite side flats."""
    s=d['smt_panel']
    p=d['pcb']
    h=p['size_xy']/2
    r=p['corner_radius']
    t=h-r
    q=h+s['routing_gap']
    f=s['tab_fillet']
    low=s['tab_y_abs']-s['tab_half_opening']
    high=s['tab_y_abs']+s['tab_half_opening']
    check(0<low<high<t and 0<f<q-h-f,'Tab / flat or end mill')
    L=s['outer_xy']
    rows=['G04 HuangTag 2x2 CNC profile - outer plus eight internal cutouts*',
          'G04 #@! TF.FileFunction,Profile,NP*','%FSLAX46Y46*%','%MOMM*%','%LPD*%',
          '%ADD10C,0.050000*%','G75*','G01*','D10*','X0Y0D02*']
    for x,y in [(L,0),(L,L),(0,L),(0,0)]:
        rows.append(pos(x,y)+'D01*')
    for ox,oy in site_centres(d):
        for k in [1,-1]:
            # Bottom window is rotated 180 degrees, with its own keying notch.
            notch=next(a for a in p['keying_notches'] if a['x']==-h*k)
            a=notch['y']*k
            nr=notch['pcb_notch_radius']
            check(-low<a-nr<a+nr<t,'Notch in tab')
            def xy(x,y):
                return pos(ox+x*k,oy+y*k)
            cur=(h,high)
            rows.append(xy(*cur)+'D02*')
            def draw(x,y,c=None,ccw=False):
                nonlocal cur
                if c:
                    check(abs(math.dist(cur,c)-math.dist((x,y),c))<1e-8,'Noncircular arc')
                    rows.extend(['G03*' if ccw else 'G02*',
                        xy(x,y)+f'I{mm(k*(c[0]-cur[0]))}J{mm(k*(c[1]-cur[1]))}D01*','G01*'])
                else:
                    rows.append(xy(x,y)+'D01*')
                cur=(x,y)
            draw(h,t)
            draw(t,h,(t,t),True)
            draw(-t,h)
            draw(-h,t,(-t,t),True)
            draw(-h,a+nr)
            draw(-h,a-nr,(-h,a))
            draw(-h,-low)
            draw(-h-f,-low-f,(-h-f,-low))
            draw(-q+f,-low-f)
            draw(-q,-low,(-q+f,-low))
            draw(-q,q-1)
            draw(-q+1,q,(-q+1,q-1))
            draw(q-1,q)
            draw(q,q-1,(q-1,q-1))
            draw(q,high)
            draw(q-f,high-f,(q-f,high))
            draw(h+f,high-f)
            draw(h,high,(h+f,high))
    return '\n'.join(rows+['M02*',''])

def array_layer(d,raw,ext):
    head,body=raw.split('G04 APERTURE END LIST*')
    check('%FSLAX46Y46*%' in head and '%MOMM*%' in head and
          '%SR' not in raw and 'D900*' not in raw and '%ADD900' not in raw,'Unsupported unit format')
    check(body.strip().endswith('M02*'),'Layer EOF')
    s=d['smt_panel']
    mark=s['mark_d'] if ext in ('gtl','gbl') else s['mark_open_d'] if ext in ('gts','gbs') else 0
    data=[head.strip().replace('TF.ProjectId,huang_tag,','TF.ProjectId,huang_tag_2x2,')]
    if mark:data.append(f'%ADD900C,{mark:.6f}*%')
    data.append('G04 APERTURE END LIST*')
    for unit,(x,y) in enumerate(site_centres(d),1):
        data.extend([f'G04 Unit {unit}*','%LPD*%','G01*'])
        for ln in body.strip().splitlines()[:-1]:
            if ln.startswith('X'):
                m=re.fullmatch(r'X(-?\d+)Y(-?\d+)((?:I-?\d+J-?\d+)?D0[123]\*)',ln)
                check(m is not None,ln)
                # I/J are relative to the arc start and must not be offset.
                xx=int(m[1])+mm(x-vf.ORIGIN)
                yy=int(m[2])+mm(y-vf.ORIGIN)
                ln=f'X{xx}Y{yy}'+m[3]
            else:
                check(ln.startswith(('G','D')) and not ln.startswith(('G90','G91')),ln)
            data.append(ln)
    if mark:
        data.extend(['G01*','%LPD*%','D900*'])
        for x,y in s['mark_centres']:data.append(pos(x,y)+'D03*')
    return '\n'.join(data+['M02*',''])

def drill(data,plated):
    name='Plated,1,2,PTH' if plated else 'NonPlated,1,2,NPTH'
    rows=['M48','; #@! TF.FileFunction,'+name,'FMAT,2','METRIC','G90']
    tools=sorted(data)
    for i,diam in enumerate(tools,1):rows.append(f'T{i}C{diam:.3f}')
    rows+=['%','G05']
    for i,diam in enumerate(tools,1):
        rows.append(f'T{i}')
        for x,y in sorted(data[diam]):rows.append(f'X{x:.4f}Y{y:.4f}')
    return '\n'.join(rows+['M30',''])

def unit_positions(d):
    for idx,(x,y) in enumerate(site_centres(d),1):
        yield idx,x-vf.ORIGIN,y-vf.ORIGIN

def refnum(ref,idx):
    # Unique panel references, e.g. U101..U401. The silk remains U1 on all units.
    m=re.fullmatch('([A-Z]+)([0-9]{1,2})',ref)
    check(m is not None,'Designator '+ref)
    return m[1]+str(idx*100+int(m[2]))

def readcsv(path):
    with path.open(encoding='utf-8-sig',newline='') as f:return list(csv.reader(f))

def write_files(d,dest):
    s=d['smt_panel']
    pth=defaultdict(list)
    npth=defaultdict(list)
    with ZipFile(SINGLE) as z,ZipFile(dest/PANEL,'w') as archive:
        def add(name,data):
            archive.writestr(ZipInfo('HuangTag_2x2-'+name),data.encode('ascii'),compress_type=ZIP_DEFLATED)
        for name in z.namelist():
            ext=name.split('.')[-1]
            data=z.read(name).decode('ascii')
            if ext=='drl':
                check('METRIC' in data,'Excellon units')
                tools={k:float(v) for k,v in re.findall(r'(?m)^T(\d+)C([0-9.]+)',data)}
                for line in data.splitlines():
                    if re.fullmatch('T[0-9]+',line):dia=tools[line[1:]]
                    if line.startswith('X'):
                        xx,yy=map(float,line[1:].split('Y'))
                        for idx,dx,dy in unit_positions(d):pth[dia].append((xx+dx,yy+dy))
            elif ext=='gko':add('Edge_Cuts.gko',profile(d))
            else:add(name.split('-',1)[1],array_layer(d,data,ext))
        for x,y in site_centres(d):
            for a,b in perforations(d):npth[s['stamp_hole_d']].append((x+a,y+b))
        npth[s['tooling_d']].extend(s['tooling_centres'])
        add('PTH.drl',drill(pth,True))
        add('NPTH.drl',drill(npth,False))
    with (dest/BOM).open('w',encoding='utf8',newline='') as f:
        writer=csv.writer(f)
        head,*rows=readcsv(OUT/'BOM_JLCPCB.csv')
        writer.writerow(head)
        for comment,refs,fp,code in rows:
            designators=[refnum(ref,idx) for idx,_,_ in unit_positions(d) for ref in refs.split(',')]
            writer.writerow([comment,','.join(designators),fp,code])
    with (dest/CPL).open('w',encoding='utf8',newline='') as f:
        writer=csv.writer(f)
        head,*rows=readcsv(OUT/'CPL_JLCPCB.csv')
        writer.writerow(head)
        for idx,x,y in unit_positions(d):
            for ref,px,py,face,ang in rows:
                writer.writerow([refnum(ref,idx),f'{x+float(px[:-2]):.4f}mm',f'{y+float(py[:-2]):.4f}mm',face,ang])

def verify_smt(b,path):
    positions=readcsv(path/CPL)
    cart=readcsv(path/BOM)
    check(positions[0]==readcsv(OUT/'CPL_JLCPCB.csv')[0] and cart[0]==readcsv(OUT/'BOM_JLCPCB.csv')[0],'Panel headers')
    by_id={s[0]:s[1:] for s in positions[1:]}
    wanted={}
    for i,(cx,cy) in enumerate(site_centres(b.d),1):
        for part in b.parts.values():
            if not part.smt or part.layer!=vf.F:continue
            ref=refnum(part.ref,i)
            check(ref in by_id,ref+' missing from panel')
            px,py,side,deg=by_id[ref]
            check(px.endswith('mm') and py.endswith('mm') and side=='Top' and
                  float(deg)==part.angle and math.dist((float(px[:-2]),float(py[:-2])),
                  (cx+part.pos[0],cy+part.pos[1]))<1e-5,ref+' panel position')
            wanted[ref]=(part.value,part.fp,part.code)
    codes={}
    for comment,refs,fp,lcsc in cart[1:]:
        for ref in refs.split(','):
            check(ref not in codes,'Duplicated panel reference '+ref)
            codes[ref]=comment,fp,lcsc
    check(codes==wanted and len(positions)-1==len(wanted)==len(by_id)==64 and len(cart)==13,'Panel BOM')
    return len(wanted)

def primitive_key(p,dx=0.,dy=0.):
    # Compare parsed RS-274X geometry after translation, including polarity,
    # aperture size, arc centres, and polygon direction. Units are nanometres.
    gp=vf.gp
    key=(type(p).__name__,p.polarity_dark)
    def xy(x,y):return (mm(x+dx),mm(y+dy))
    if isinstance(p,gp.Circle):return key+xy(p.x,p.y)+(mm(p.r),)
    if isinstance(p,gp.Rectangle):return key+xy(p.x,p.y)+(mm(p.w),mm(p.h),p.rotation)
    if isinstance(p,(gp.Line,gp.Arc)):
        key+=xy(p.x1,p.y1)+xy(p.x2,p.y2)+(mm(p.width),)
        if isinstance(p,gp.Arc):key+=xy(p.cx,p.cy)+(p.clockwise,)
        return key
    if isinstance(p,gp.ArcPoly):
        check(not any(item and item[0] is not None for item in p.arc_centers),'Non-linear unit polygon')
        return key+tuple(xy(x,y) for x,y in p.outline)
    raise ValueError(str(type(p)))

def read_gerbers(file):
    layers={}
    with ZipFile(file) as z,TemporaryDirectory(dir=WORK) as tmp:
        check(z.testzip() is None and len(z.namelist())==11,'Panel zip')
        for name in z.namelist():
            suffix=Path(name).suffix[1:]
            key=('npth' if name.endswith('-NPTH.drl') else 'drl') if suffix=='drl' else suffix
            check(key not in layers,'Duplicate '+key)
            p=Path(tmp)/('board.'+suffix)
            p.write_bytes(z.read(name))
            gerb=(vf.ExcellonFile if suffix=='drl' else vf.GerberFile).open(p)
            layers[key]=[obj for o in gerb.objects for obj in o.to_primitives(unit=vf.MM)]
        check(set(layers)==vf.EXTENSIONS|{'npth'},'Panel inventory')
    return layers

def verify_panel(b,path):
    s=b.d['smt_panel']
    w=verify_smt(b,path)
    unit,ref=vf.parse(SINGLE)
    cam=read_gerbers(path/PANEL)
    sites=site_centres(b.d)
    counts={}
    for ext in sorted(set(ref)-{'gko'}):
        expected=Counter(primitive_key(o,dx,dy) for i,dx,dy in unit_positions(b.d) for o in ref[ext])
        if ext in ('gtl','gbl','gts','gbs'):
            radius=s['mark_d' if ext.endswith('l') else 'mark_open_d']/2
            expected.update([('Circle',True,mm(x),mm(y),mm(radius)) for x,y in s['mark_centres']])
        actual=Counter(primitive_key(o) for o in cam[ext])
        if expected!=actual:raise ValueError(f'Panel geometry {ext}: {len(expected-actual)} missing, {len(actual-expected)} extra')
        counts[ext]=sum(actual.values())
    check(counts['gtp']==280 and counts['gbp']==8 and counts['drl']==140,'Pads / holes')
    np=cam['npth']
    check(all(isinstance(o,vf.gp.Circle) for o in np),'NPTH format')
    holes=Counter((round(o.x,5),round(o.y,5),round(2*o.r,4)) for o in np)
    expected=Counter((round(cx+x,5),round(cy+y,5),s['stamp_hole_d']) for cx,cy in sites for x,y in perforations(b.d))
    expected.update((x,y,s['tooling_d']) for x,y in s['tooling_centres'])
    check(holes==expected and len(holes)==44,'Panel tooling and stamp drills')
    loops=linemerge([vf.centerline(o) for o in cam['gko']])
    check(len(loops.geoms)==9 and all(ln.is_ring for ln in loops.geoms),'Outer or cutout not closed')
    outer,*slots=sorted(loops.geoms,key=lambda q:-Polygon(q).area)
    body=Polygon(outer,slots)
    L=s['outer_xy']
    check(body.is_valid and Polygon(outer).equals(box(0,0,L,L)),'Panel shape')
    # A mill must enter each slot and there must be no hidden sharp internal corners.
    for ring in slots:
        window=Polygon(ring)
        inset=window.buffer(-.60,quad_segs=96)
        check(inset.geom_type=='Polygon' and window.difference(inset.buffer(.60,quad_segs=96)).area<.003,'1.2 mm router access')
    clearance=min(Point(x,y).distance(body.boundary)-d/2 for x,y,d in holes)
    check(clearance>=.30,'NPTH and slots too close')
    pitch=min(math.dist(a[:2],c[:2])-(a[2]+c[2])/2 for a in holes for c in holes if a!=c)
    check(pitch>=.35,'NPTH web')
    cutouts=unary_union([Point(x,y).buffer(d/2,quad_segs=64) for x,y,d in holes])
    panel=body-cutouts
    check(panel.geom_type=='Polygon' and panel.is_valid and panel.buffer(-.13).geom_type=='Polygon','Detached unit')
    markclear=min(Point(x,y).distance(panel.boundary)-s['mark_open_d']/2 for x,y in s['mark_centres'])
    check(markclear>=.5,'Fiducial opening near routing')
    margin={}
    for ext in ('gtl','gbl','gts','gbs','gto','gbo','gtp','gbp'):
        space=min(unit[ext].distance(Point(x,y))-s['stamp_hole_d']/2 for x,y in perforations(b.d))
        check(space>=.30,'Breakaway violates '+ext)
        margin[ext]=round(space,5)
    h=b.d['pcb']['size_xy']/2
    for cx,cy in sites:
        rect=box(cx-h,cy-h,cx+h,cy+h)
        nominal=affinity.translate(unit['gko'],cx,cy)
        check((rect.intersection(body)).symmetric_difference(nominal).area<.002,'Altered board profile')
        check(panel.contains(Point(cx,cy)),'Missing board centre')
        for x,y in perforations(b.d):
            check(unit['gko'].boundary.distance(Point(x,y))<.0001,'Hole off outline')
        for notch in b.d['pcb']['keying_notches']:
            edge=notch['x']
            center=notch['y']
            start=math.copysign(s['tab_y_abs'],edge)
            check(abs(start-center)-s['tab_half_opening']>notch['pcb_notch_radius'],'Key blocked')
        check(s['tab_y_abs']+s['tab_half_opening']<b.d['pcb']['antenna_keepout']['y_min'],'Antenna tab')
    return dict(revision='R'+b.d['version'],size_mm=[L,L],centres_mm=sites,step_mm=sites[1][0]-sites[0][0],
        units=4,top_mounts=w,top_skus=12,closed_contours=9,connected_frame=True,
        plating_drills=counts['drl'],npth_tooling=4,npth_breakaway=40,marks_per_side=4,verified_primitive_counts=counts,
        minimum_npth_web_mm=round(pitch,5),minimum_npth_to_mill_mm=round(clearance,5),
        edge_holes_to_unit_layers_mm=margin,minimum_mark_opening_to_cut_mm=round(markclear,4),
        layers_match_unit=True,no_tabs_on_antenna_or_keys=True,
        source_sha256=sha(SINGLE),files={f:sha(path/f) for f in (PANEL,BOM,CPL)}),panel,unit

def render(panel,unit,b,dest):
    import matplotlib
    matplotlib.use('Agg')
    from matplotlib.path import Path as PlotPath
    from matplotlib.patches import PathPatch, Circle
    from matplotlib import pyplot as plt
    from shapely.geometry.polygon import orient
    from draw_piezo import label, rounded, INK, TEAL, MUTED, WHITE, GOLD
    fig=plt.figure(figsize=(14,9),dpi=195,facecolor='#f4f7f8')
    main=fig.add_axes((0,0,1,1))
    main.set(xlim=(0,140),ylim=(0,90),aspect='equal')
    main.axis('off')
    ax=fig.add_axes((.022,.032,.577,.86))
    ax.set(xlim=(-2,82),ylim=(-2,82),aspect='equal')
    ax.axis('off')
    def shape(poly,color,dx=0,dy=0):
        paths=[]
        for piece in vf.polygons(poly):
            outer=orient(piece,1)
            for loop in [outer.exterior,*outer.interiors]:
                paths.append(PlotPath([(x+dx,y+dy) for x,y in loop.coords],closed=True))
        if paths:ax.add_patch(PathPatch(PlotPath.make_compound_path(*paths),facecolor=color,lw=0))
    shape(panel,'#125653')
    s=b.d['smt_panel']
    for cx,cy in site_centres(b.d):
        for key,color in [('gtl','#188071'),('gts',GOLD),('gto',WHITE),('drl','#081f29')]:
            shape(unit[key],color,cx,cy)
    for x,y in s['mark_centres']:ax.add_patch(Circle((x,y),.5,color=GOLD,lw=0))
    label(main,4.6,85,'HUANG-TAG   /   R1.2C',16,TEAL,True)
    label(main,80,85,'标准型 SMT    /    同向四拼',21,INK,True,'right')
    label(main,87,85,'80 × 80 mm     ·     2 层     ·     0.60 mm',16,INK,True)
    rounded(main,(85,5),51,74,WHITE,2)
    for y,head,lines in [
        (74,'01   已拼好，四块均为顶面朝上',[
            '只上传四拼 Gerber 和配套 BOM、CPL。','每拼 4 块主板，共 64 个贴片位。','不要再次拼板、镜像或重复阵列坐标。']),
        (55,'02   按板心坐标复核位号',[
            '左上  3xx (22,58)      右上  4xx (58,58)','左下  1xx (22,22)      右下  2xx (58,22)','例如左下 U101 对应小板丝印 U1。']),
        (36,'03   核对工艺边和分板孔',[
            '外框 6 mm，中心筋 4 mm，间隔 2 mm。','每面 4 个光学点，4 个定位孔贯穿整拼。','每板两侧各 5 个无铜孔，避开天线和缺口。']),
        (17,'04   分板后再装电池扣和蜂鸣片',[
            '请工厂支撑分板、修平残边。勿扭折薄板。','BT1 和 PZ1 手焊。首烧前取出电池。'])]:
        label(main,87.7,y,head,15,TEAL,True)
        for i,line in enumerate(lines): label(main,87.7,y-4.9-3.7*i,line,11.8,MUTED)
    fig.savefig(dest,facecolor=fig.get_facecolor())
    plt.close(fig)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--build',action='store_true')
    args=parser.parse_args()
    b=Board(dimensions())
    WORK.mkdir(exist_ok=True)
    check(sha(SINGLE)==json.loads((HERE/'verification/fabrication.json').read_bytes())['zip_sha256'],'CAM mismatch')
    vf.assembly_check(b,OUT)
    if args.build:
        with TemporaryDirectory(dir=WORK) as tmp:
            folder=Path(tmp)
            write_files(b.d,folder)
            spec,body,unit=verify_panel(b,folder)
            render(body,unit,b,folder/PREVIEW)
            spec['files'][PREVIEW]=sha(folder/PREVIEW)
            DEST.mkdir(exist_ok=True)
            for f in spec['files']:(folder/f).replace(DEST/f)
            REPORT.write_text(json.dumps(spec,indent=2)+'\n','utf8',newline='\n')
    else:
        spec,_,_=verify_panel(b,DEST)
        spec['files'][PREVIEW]=sha(DEST/PREVIEW)
        check(json.loads(json.dumps(spec))==json.loads(REPORT.read_bytes()),'Stale panel report')
    print('PASS 4 units, 64 SMT parts, 9 closed loops, 140 plated and 44 non-plated holes, two-sided fiducials')

if __name__=='__main__':
    main()
