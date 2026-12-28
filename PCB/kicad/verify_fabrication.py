"""Read the production ZIP independently of KiCad. Work in mm, board-centred Y-up."""
import csv
from collections import Counter, defaultdict
from pathlib import Path
import json
from tempfile import TemporaryDirectory
import zipfile

from gerbonara import GerberFile, ExcellonFile
from gerbonara import graphic_primitives as gp
from gerbonara.utils import approximate_arc, MM
from shapely import affinity
from shapely.geometry import LineString, Point, Polygon, box
from shapely.ops import unary_union, linemerge

from generate_kicad_and_jlcpcb import B, F, HERE, OUT, CLR, WORK, check, xy, ORIGIN

EXTENSIONS = {'gtl','gbl','gts','gbs','gtp','gbp','gto','gbo','gko','drl'}

def centerline(p):
    if isinstance(p,gp.Line):
        return LineString([(p.x1,p.y1),(p.x2,p.y2)])
    pts = list(approximate_arc(p.cx,p.cy,p.x1,p.y1,p.x2,p.y2,p.clockwise,max_error=.00025))
    pts[0],pts[-1] = (p.x1,p.y1),(p.x2,p.y2)
    return LineString(pts)

def shape(p):
    if isinstance(p,gp.Circle):
        g = Point(p.x,p.y).buffer(p.r,quad_segs=128)
    elif isinstance(p,gp.Rectangle):
        g = box(p.x-p.w/2,p.y-p.h/2,p.x+p.w/2,p.y+p.h/2)
        if p.rotation:
            g = affinity.rotate(g,-p.rotation,origin=(p.x,p.y),use_radians=True)
    elif isinstance(p,(gp.Line,gp.Arc)):
        g = centerline(p).buffer(p.width/2,quad_segs=48)
    elif isinstance(p,gp.ArcPoly):
        path = p.approximate_arcs(max_error=.0002).outline if p.arc_centers else p.outline
        # RS-274X uses cut-ins for plane holes. Remove only doubled outline edges.
        g = Polygon(path).buffer(0)
    else:
        raise TypeError(type(p))
    return affinity.translate(g,-ORIGIN,-ORIGIN)

def polygons(s):
    if s.is_empty:
        return []
    if s.geom_type=='Polygon':
        return [s]
    return [v for c in s.geoms for v in polygons(c)]

def flatten(prims):
    current, batch, dark = Polygon(), [], True
    for p in prims:
        if p.polarity_dark!=dark:
            block=unary_union(batch)
            current = current.union(block) if dark else current.difference(block)
            dark, batch = p.polarity_dark,[]
        batch.append(shape(p))
    block=unary_union(batch)
    return current.union(block) if dark else current.difference(block)

def parse(zip_path):
    WORK.mkdir(exist_ok=True)
    layers, prims = {},{}
    with TemporaryDirectory(dir=WORK) as tmp, zipfile.ZipFile(zip_path) as z:
        check(z.testzip() is None, 'ZIP CRC')
        check(len(z.namelist())==10 and {Path(n).suffix[1:] for n in z.namelist()}==EXTENSIONS, 'Gerber inventory')
        for name in z.namelist():
            ext = Path(name).suffix[1:]
            path = Path(tmp)/('board.'+ext)
            path.write_bytes(z.read(name))
            gerb = (ExcellonFile if ext=='drl' else GerberFile).open(path)
            ps = [p for o in gerb.objects for p in o.to_primitives(unit=MM)]
            check(ps,'Empty layer '+ext)
            prims[ext]=ps
            if ext=='gko':
                check(len(ps)==12 and sum(isinstance(p,gp.Arc) for p in ps)==6,'Profile entities')
                loop = linemerge([centerline(p) for p in ps])
                check(loop.is_ring,'Open profile')
                layers[ext] = affinity.translate(Polygon(loop),-ORIGIN,-ORIGIN)
            else:
                layers[ext]=flatten(ps)
    return layers,prims

def components(b,layers,split):
    """Union per-layer copper, then link layers only at checked plated barrels."""
    pieces = {}
    parent = {}
    def root(i):
        while parent[i]!=i:
            parent[i]=parent[parent[i]]
            i=parent[i]
        return i
    for face,ext in [(F,'gtl'),(B,'gbl')]:
        g=layers[ext].difference(layers['drl'])
        if split and face==F:
            # A virtual slot cuts only the designed NT1 short. Any other path is an error.
            x,y = b.parts['NT1'].pos
            g=g.difference(box(x-.32,y-.05,x+.32,y+.05))
        for i,p in enumerate(polygons(g)):
            if p.area>1e-7:
                key=(face,i)
                parent[key]=key
                pieces[key]=p

    def locate(probe,face,desc):
        ids=[k for k,p in pieces.items() if k[0]==face and p.covers(probe)]
        check(len(ids)==1, f'{desc} not on exactly one copper island {face}: {ids}')
        return ids[0]

    for via in b.vias:
        x,y=via.pos
        ring=Point(x+via.drill/2+.065,y)
        a,c = (locate(ring,s,str(via.pos)) for s in (F,B))
        parent[root(a)]=root(c)

    def expected(p):
        if not split and p.net=='RF_FEED':
            return 'GND'
        return p.net or 'NC-'+p.label

    labels=defaultdict(set)
    ids=defaultdict(set)
    for pad in b.pads.values():
        key = locate(Point(pad.pos),pad.layer,pad.label)
        n = expected(pad)
        labels[root(key)].add(n)
        ids[n].add(root(key))
    short={str(i):sorted(names) for i,names in labels.items() if len(names)>1}
    opens={n:sorted(keys) for n,keys in ids.items() if len(keys)>1}
    check(not short and not opens, f'Copper graph (split={split}) shorts={short}, opens={opens}')
    for v in b.vias:
        x,y=v.pos
        k = locate(Point(x+v.drill/2+.065,y),F,str(v.pos))
        check(labels[root(k)]=={v.net},'Via assigned to wrong copper '+str(v))
    stray=[(key,round(p.area,5)) for key,p in pieces.items() if not labels[root(key)]]
    check(not stray,'Orphan copper '+str(stray))
    if split:
        check(len(ids)==14+16,'Functional nets and NC isolation')
        return 14
    gaps={}
    for side in (F,B):
        group=[(next(iter(labels[root(k)])),geom) for k,geom in pieces.items() if k[0]==side]
        gap,n,m=min((a.distance(c),n,m) for i,(n,a) in enumerate(group) for m,c in group[i+1:] if m!=n)
        check(gap>=CLR-.00001, f'Gerber copper gap {n}/{m} {gap:.5f} mm')
        gaps[side]=[round(gap,5),n,m]
    return gaps

def verify_layers(b,layers,prims):
    outline=layers['gko']
    deviation = outline.boundary.hausdorff_distance(b.outline.boundary)
    check(deviation < .001,'Profile mismatch '+str(deviation))
    check(all(isinstance(v,gp.Circle) for v in prims['drl']),'Expected round plated holes')
    holes = Counter((round(v.x,3),round(v.y,3),round(v.r*2,3)) for v in prims['drl'])
    check(holes==Counter((*xy(*v.pos),v.drill) for v in b.vias),'Drill file does not match routed vias')
    thermal = [v for v in b.vias if b.pads['U1.29'].shape().contains(Point(v.pos))]
    check(len(thermal)==4 and all(v.net=='GND' and v.drill==.3 for v in thermal),'EP via count/net')
    data = {'profile_max_error_mm':round(deviation,6),'drill_count':len(holes),
            'drill_diameters_mm':dict(Counter(v.drill for v in b.vias)), 'ep_thermal_vias':len(thermal)}
    for side,prefix in [(F,'gt'),(B,'gb')]:
        cu,mask,paste,silk=[layers[prefix+e] for e in 'lspo']
        check(cu.within(outline) and cu.distance(outline.boundary)>=.299,'Copper-to-edge '+side)
        check(outline.contains(silk) and silk.distance(mask)>=.149,'Legend clearance '+side+' '+str(silk.distance(mask)))
        for v in b.vias:
            margin=Point(v.pos).distance(silk)-v.drill/2
            check(margin>=.149,f'Legend to drill {side} {v.pos} {margin:.3f}')
        pads = [p for p in b.pads.values() if p.layer==side]
        windows=polygons(mask)
        check(len(windows)==sum(p.mask for p in pads),'Merged or missing mask windows '+side)
        dam=min(p.distance(q) for i,p in enumerate(windows) for q in windows[i+1:])
        check(dam>=.0999,f'Thin solder mask {side} {dam:.4f} mm')
        cu_guard = cu.buffer(.003)
        for p in pads:
            check(cu_guard.covers(p.shape()),'Land mismatch '+p.label)
            check(mask.covers(Point(p.pos))==p.mask,'Mask at '+p.label)
            if p.mask:
                check(mask.buffer(.002).covers(p.shape()),'Missing mask opening '+p.label)
        for v in b.vias:
            check(cu.buffer(.001).covers(v.shape()),'Missing via ring '+str(v))
        # KiCad polygonizes rounded primitive caps on the custom printed resonator.
        standard = [t.shape() for t in b.tracks if t.layer==side and t.net!='RF_FEED']
        check(cu_guard.covers(unary_union(standard)),'Route loss '+side)
        if side==F:
            aerial = unary_union([t.shape() for t in b.tracks if t.net=='RF_FEED'])
            check(cu.buffer(.012).covers(aerial),'Printed IFA profile loss')
        expected_mask=unary_union([p.shape().buffer(.025) for p in pads if p.mask])
        check(mask.difference(expected_mask.buffer(.01)).area<.01,'Unexpected mask '+side)
        deposits = [p.shape() for p in pads if p.paste]
        if side==F:
            x,y=b.pads['U1.29'].pos
            for i in (-.94,0,.94):
                for j in (-.94,0,.94):
                    deposits.append(box(x+i-.32,y+j-.32,x+i+.32,y+j+.32))
        check(unary_union(deposits).symmetric_difference(paste).area<.002,'Stencil mismatch '+side)
        check(paste.disjoint(layers['drl']),'Stencil crosses drill')
        air = cu.intersection(b.keepout)
        if side==F:
            expected=unary_union([t.shape() for t in b.tracks if t.net=='RF_FEED']).intersection(b.keepout)
            check(air.difference(expected.buffer(.01)).area<.001,'Unintended copper in antenna window')
        else:
            check(air.is_empty,'Rear RF keepout')
        data[side]={'copper_mm2':round(cu.area,3),'edge_clearance_mm':round(cu.distance(outline.boundary),5),
                    'min_mask_web_mm':round(dam,5),'mask_to_silk_mm':round(silk.distance(mask),5),'stencil_apertures':len(deposits),
                    'RF_window_copper_mm2':round(air.area,3)}
    data['as_fabricated_min_clearance_mm']=components(b,layers,False)
    data['nets_after_virtual_NT1_cut']=components(b,layers,True)
    data['pad_netlist']={n:sorted(p.label for p in b.pads.values() if p.net==n) for n in b.nets}
    return data

def assembly_check(b,folder):
    import xml.etree.ElementTree as tree
    # The actual netlist and positions exported by kicad-cli, not the writer's input.
    names={}
    for element in tree.parse(HERE/'verification'/'nets.xml').iter('net'):
        name=element.attrib['name']
        for node in element.findall('node'):
            key=node.get('ref')+'.'+node.get('pin')
            check(key not in names,'Multiple schematic nets for '+key)
            names[key]='' if name.startswith('unconnected-') else name
    check(names=={p.label:p.net for p in b.pads.values()}, 'Schematic pin/net mismatch')
    def rows(path):
        with path.open(encoding='utf-8-sig',newline='') as f:
            return list(csv.DictReader(f))
    pos = {row['Ref']:row for row in rows(HERE/'verification'/'positions.csv')}
    check(pos.keys()=={p.ref for p in b.parts.values() if p.smt},'Native position file mismatch')
    for both in (False,True):
        suffix=('_BothSides' if both else '')+'.csv'
        wanted={p.ref:p.code for p in b.parts.values() if p.smt and (p.layer==F or both)}
        bom = {}
        for r in rows(folder/('BOM_JLCPCB'+suffix)):
            for k in r['Designator'].split(','):
                check(k not in bom,'Duplicate BOM '+k)
                check(k in b.parts and r['Footprint']==b.parts[k].fp and r['Comment']==b.parts[k].value,
                      'BOM description/footprint '+k)
                bom[k]=r['LCSC Part #']
        cpl = rows(folder/('CPL_JLCPCB'+suffix))
        check(bom==wanted and Counter(p['Designator'] for p in cpl)==Counter(wanted.keys()),'BOM/CPL disagreement')
        for item in cpl:
            key=item['Designator']
            measured=pos[key]
            check(measured['Package']==b.parts[key].fp and measured['Val']==b.parts[key].value,
                  key+' native position metadata')
            coords=tuple(float(item['Mid '+axis].removesuffix('mm')) for axis in 'XY')
            check(all(abs(float(measured['Pos'+a])-v)<1e-4 for a,v in zip('XY',coords)),key+' placement')
            check(item['Layer'].lower()==measured['Side'].lower() and
                  (float(item['Rotation'])-float(measured['Rot']))%360==0,key+' side/rotation')
    for pin,quadrant in [('U1.1',(-1,1)),('Q1.1',(-1,1)),('Q1.2',(-1,-1)),
                         ('Q1.3',(1,0)),('D1.1',(1,0)),('Y1.1',(-1,1)),('Y1.3',(1,-1))]:
        pad=b.pads[pin]
        diff=tuple((a>c)-(a<c) for a,c in zip(pad.pos,b.parts[pad.ref].pos))
        check(diff==quadrant,'Orientation '+pin)
    return {'BOM_top':len(pos)-1,'BOM_both':len(pos),'CPL_checked_against_KiCad':len(pos),'schematic_pins_checked':len(names)}

def render(b,layers,dest):
    """Plot real CAM objects. Bottom view is mirrored exactly once; overlay is not mirrored."""
    import matplotlib
    matplotlib.use('Agg')
    import matplotlib.pyplot as plt
    from matplotlib.patches import PathPatch, Circle
    from matplotlib.path import Path as MPath
    from shapely.geometry.polygon import orient
    fig,axes = plt.subplots(1,3,figsize=(19.2,8.1),dpi=260,facecolor='#eef2f3')
    fig.subplots_adjust(left=.025,right=.975,bottom=.144,top=.837,wspace=.052)
    def tx(x,y,t,size,color='#132f3b',bold=False):
        fig.text(x,y,t,fontsize=size,color=color,ha='left',va='center',weight='bold' if bold else 'normal')
    def draw(ax,geom,col,alpha=1):
        if geom.is_empty:
            return
        pieces = []
        for poly in polygons(geom):
            poly=orient(poly,sign=1)
            for ring in [poly.exterior,*poly.interiors]:
                pieces.append(MPath(list(ring.coords),closed=True))
        if pieces:
            ax.add_patch(PathPatch(MPath.make_compound_path(*pieces),facecolor=col,lw=0,alpha=alpha))
    tx(.035,.936,'HUANG-TAG',21,bold=True)
    tx(.185,.936,'/    FABRICATION REVIEW     1.2C',12,'#386077')
    tx(.703,.936,'28 × 28 mm      R7.2      0.6 mm FR-4      2 Cu',12,bold=True)
    for i,ax in enumerate(axes):
        ax.set(aspect='equal',xlim=(-15.6,15.6),ylim=(-15.6,15.6))
        ax.axis('off')
        x=.035+i*.322
        tx(x,.852,['01    FRONT   /   component side','02    BACK   /   viewed from battery side',
                    '03    X-RAY   /   viewed from front'][i],11.5,bold=True)
        draw(ax,layers['gko'],'#0a362e' if i==0 else '#092d4a' if i==1 else '#111d2b')
        if i<2:
            prefix=['gt','gb'][i]
            if i==1:
                ax.invert_xaxis()
            draw(ax,layers[prefix+'l'],['#137260','#1b567e'][i])
            draw(ax,layers[prefix+'s'].intersection(layers[prefix+'l']),'#ffcd6b')
            draw(ax,layers[prefix+'o'],'#fbfffe')
        else:
            draw(ax,layers['gbl'],'#427db1',.49)
            draw(ax,layers['gtl'],'#c58c75',.41)
            # Show all actual lands and routes over the combined planes, clipped to the Gerber.
            for side,name,color in [(B,'gbl','#4dd5ff'),(F,'gtl','#ff9565')]:
                traces=[p.shape() for p in b.pads.values() if p.layer==side and p.label!='BT1.3']
                traces += [t.shape() for t in b.tracks if t.layer==side]
                draw(ax,layers[name].intersection(unary_union(traces)),color,.95)
            ax.add_patch(Circle((0,-5.5),8.5,fill=False,lw=.86,ls=(0,(4,3)),ec='#ffffff'))
            ax.add_patch(Circle((0,-3.2),6.5,fill=False,lw=.66,ec='#4dd5ff'))
            ax.plot([-13.85,13.85],[7.8,7.8],color='#a6fc96',lw=.85,ls=(0,(5,3)))
        draw(ax,layers['drl'],'#071b22')
    tx(.035,.103,'White    legend        Gold    exposed copper',10,'#236551',True)
    tx(.357,.103,'Mirrored view    /    5 ISP contacts    /    Ø13 mm return',10,'#1b567e',True)
    tx(.680,.103,'Orange    front        Blue    back        Dashed    Ø17 mm rim',10,'#475b78',True)
    tx(.035,.050,'SCALE',8.5,bold=True)
    tx(.080,.050,'1 division = 1 mm',8.5)
    x0=.167
    ds=axes[0].get_position().width/31.2
    for i in range(10):
        fig.add_artist(plt.Rectangle((x0+i*ds,.044),ds,.012,transform=fig.transFigure,
                                    facecolor='#25465b' if i%2==0 else '#b6c9d0',linewidth=0))
    tx(.357,.050,'CPL coordinates are always measured from the front, with the origin at lower left.',9.2)
    tx(.773,.050,'Green dash    RF boundary at Y = +7.80 mm',9.2)
    fig.savefig(dest,facecolor=fig.get_facecolor())
    plt.close(fig)

def verify(b,folder,clearance,version):
    import hashlib
    archive = folder/'HuangTag_Gerber.zip'
    layers,primitives = parse(archive)
    data=verify_layers(b,layers,primitives)
    data.update(assembly_check(b,folder))
    data.update({'KiCad':version,'source_model_gaps_mm':clearance,
                 'zip_sha256':hashlib.sha256(archive.read_bytes()).hexdigest()})
    render(b,layers,folder/'gerber_preview.png')
    (HERE/'verification'/'fabrication.json').write_text(json.dumps(data,indent=2)+'\n',encoding='utf8')
    print('Copper graph + mask + stencil + position check OK',data['as_fabricated_min_clearance_mm'])

if __name__=='__main__':
    from generate_kicad_and_jlcpcb import Board,dimensions,verify_routing_and_drc
    b = Board(dimensions())
    import hashlib
    verify_routing_and_drc(b)
    layers,primitives=parse(OUT/'HuangTag_Gerber.zip')
    reference=json.loads((HERE/'verification'/'fabrication.json').read_text(encoding='utf8'))
    check(reference['zip_sha256']==hashlib.sha256((OUT/'HuangTag_Gerber.zip').read_bytes()).hexdigest(),'ZIP changed')
    print(verify_layers(b,layers,primitives))
    print(assembly_check(b,OUT))
