"""Editable, project-local KiCad 8 footprints, symbols, schematic and layout.

All footprint rotations are in degrees CCW viewed from the top. KiCad stores
pad centres in local coordinates, but stores their angles in board coordinates.
"""
import json
from collections import defaultdict

from generate_kicad_and_jlcpcb import HERE, F, B, uid, rotate, edges, ground_contour, PARTS, check

PROJECT = 'huang_tag'
ROOT_ID = uid('sheet')
FONT = '(effects (font (size 1.27 1.27)))'

def pair(x,y):
    return f'{x+0.:.6f} {y+0.:.6f}'

def pt(position):
    x,y = position
    return pair(100+x,100-y)

def pc_net(p):
    if p.net:
        return p.net
    label = U1_NAMES[int(p.pin)-1].replace('/','{slash}')
    return f'unconnected-({p.ref}-{label}-Pad{p.pin})'

def net(b, name):
    return f'(net {b.numbers[name]} "{name}")'

def project():
    data = {
        'meta':{'filename':'huang_tag.kicad_pro','version':1},
        'board':{'design_settings':{'meta':{'version':2}, 'rules':{
            'min_clearance':.15,'min_copper_edge_clearance':.30,'min_track_width':.15,
            'min_hole_clearance':.20,'min_hole_to_hole':.25,'min_through_hole_diameter':.30,
            'min_via_annular_width':.125,'min_via_diameter':.55,
            'min_text_height':.7,'min_text_thickness':.15,'min_silk_clearance':.15,
            'solder_mask_to_copper_clearance':.075}}},
        'net_settings':{'meta':{'version':3},'classes':[
            {'name':'Default','clearance':.15,'track_width':.2,'via_diameter':.6,'via_drill':.3,
             'microvia_diameter':.3,'microvia_drill':.1,'diff_pair_gap':.2,'diff_pair_width':.18,
             'diff_pair_via_gap':.2,'bus_width':12,'wire_width':6,'line_style':0,
             'pcb_color':'rgba(0, 0, 0, 0.000)','schematic_color':'rgba(0, 0, 0, 0.000)'}]},
        'sheets':[[ROOT_ID,'Root']],
    }
    return json.dumps(data,indent=2)+'\n'

def sourcing(b,ref,y):
    # Both files carry the manufacturer's full orderable part number.
    p = b.selection.get(ref)
    if not p:
        return [('Assembly','DNP - NO STENCIL',y)] if ref in ('C10','C11') else []
    fields = [('Manufacturer',p['vendor'],y),('MPN',p['mpn'],y),('LCSC URL',p['product_url'],y),
              ('Datasheet',p['specification'],y),('Assembly',p['mount'],y)]
    if ref=='PZ1':
        fields += [('Leads','1 PZ+ RED / 2 PZ- BLACK | HAND SOLDER ONLY',y),
                   ('Free resonance','6.0 +/-0.5 kHz',y)]
    return fields


def footprint(b, part, library=False):
    ref, fp = part.ref, part.fp
    face = 'F' if library else part.layer[0]
    angle = 0 if library else part.angle
    if library:
        lines = [f'(footprint "{fp}" (version 20240108) (generator "huang_tag") (layer "F.Cu")']
    else:
        lines = [f'(footprint "HuangTag:{fp}" (layer "{part.layer}") (uuid "{uid("fp/"+ref)}")',
                 f'(at {pt(part.pos)} {angle})']
    if ref=='NT1':
        lines.append('(net_tie_pad_groups "1,2")')
    for key,value,dy in [('Reference','REF**' if library else ref,-2),
                         ('Value',fp if library else part.value,2),
                         ('LCSC',part.code,3),*(() if library else capacitor_fields(ref,4)+sourcing(b,ref,5))]:
        if key=='LCSC' and (library or not value):
            continue
        lines.append(f'(property "{key}" "{value}" (at 0 {dy} 0) (layer "{face}.Fab") (hide yes) '
                     '(effects (font (size 0.8 0.8) (thickness 0.12))))')
    if not library:
        lines.append(f'(path "/{uid("symbol/"+ref)}")')
        lines.append('(sheetname "Root") (sheetfile "huang_tag.kicad_sch")')
    lines.append('(attr smd'+(' dnp' if ref in ('C10','C11') else '')+(' exclude_from_pos_files exclude_from_bom' if not part.code else (' exclude_from_pos_files' if not part.smt else ''))+')')
    if ref in PARTS and ref!='BT1':
        body = b.d['components_top'][PARTS[ref][0]]
        w,h = body['w'],body['h']
        if (body['rotation_deg']-part.angle)%180:
            w,h = h,w
        lines.append(f'(fp_rect (start {-w/2} {-h/2}) (end {w/2} {h/2}) '
                     f'(stroke (width 0.10) (type solid)) (fill none) (layer "{face}.Fab"))')
    if ref=='PZ1':
        for radius in (7.5,5.5):
            lines.append(f'(fp_circle (center 0 0) (end {radius} 0) (stroke (width 0.1) (type solid)) (fill none) (layer "F.Fab"))')
    if ref=='BT1':
        lines.append(f'(fp_circle (center 0 0) (end 10 0) (stroke (width 0.10) (type solid)) (fill none) (layer "{face}.Fab"))')
    if ref=='NT1':
        lines.append('(fp_line (start 0 -0.36) (end 0 0.36) (stroke (width 0.50) (type solid)) (layer "F.Cu"))')
    for p in b.pads.values():
        if p.ref != ref:
            continue
        u,v = rotate(p.pos[0]-part.pos[0],p.pos[1]-part.pos[1], -part.angle)
        if library and part.layer==B:
            v = -v
        w,h = (p.h,p.w) if part.angle%180 else (p.w,p.h)
        layers = [face+'.Cu']
        if p.paste:
            layers.append(face+'.Paste')
        if p.mask:
            layers.append(face+'.Mask')
        layers = ' '.join('"'+ly+'"' for ly in layers)
        shape = 'circle' if p.circle else 'rect'
        assign = '' if library else net(b,pc_net(p)) + f' (uuid "{uid("pad/"+p.label)}")'
        copper = ''
        if p.label=='NT1.1':
            # The resonator is one solder-masked printed element, including its open end.
            # Represent the radiator as native copper inside its footprint, not a dangling wire.
            shape='custom'
            arms=[]
            for t in b.tracks:
                if t.net!='RF_FEED' or t.start==b.pads['C6.2'].pos:
                    continue
                def local(q):
                    return pair(q[0]-p.pos[0],p.pos[1]-q[1])
                arms.append(f'(gr_line (start {local(t.start)}) (end {local(t.end)}) (width {t.width}))')
            copper = '(options (clearance outline) (anchor rect)) (primitives '+' '.join(arms)+')'
        lines.append(f'(pad "{p.pin}" smd {shape} (at {pair(u,-v)} {angle}) (size {w} {h}) (layers {layers}) {assign} {copper})')
    if ref=='U1':
        # 54.5% area coverage. The four drill centres fall in the intersections of the webs.
        for x in (-.94,0,.94):
            for y in (-.94,0,.94):
                lines.append(f'(pad "" smd rect (at {x} {y} {angle}) (size 0.64 0.64) (layers "F.Paste"))')
    if ref=='PZ1':
        lines.append('(model "${KIPRJMOD}/HuangTag_PZ1_D15_Wired.step" (offset (xyz 0 0 0)) '
                     '(scale (xyz 1 1 1)) (rotate (xyz 0 0 0)))')
    return '\n    '.join(lines)+'\n  )'

def silk():
    lines=[]
    # Gerber B.SilkS is mirrored in top view. All legends are read from the assembled side.
    def label(side,txt,x,y,h=.8,w=None):
        mirror = '(justify mirror)' if side=='B' else ''
        lines.append(f'(gr_text "{txt}" (at {pt((x,y))} 0) (layer "{side}.SilkS") '
                     f'(uuid "{uid(side+txt+str(x))}") (effects (font (size {h} {w or h}) (thickness 0.15)) {mirror}))')
    def mark(x,y,r=.2):
        lines.append(f'(gr_circle (center {pt((x,y))}) (end {pt((x+r,y))}) '
                     f'(stroke (width 0.10) (type solid)) (fill solid) (layer "F.SilkS") (uuid "{uid("dot"+str(x))}"))')
    def bar(p,q):
        lines.append(f'(gr_line (start {pt(p)}) (end {pt(q)}) (stroke (width 0.18) (type solid)) '
                     f'(layer "F.SilkS") (uuid "{uid(str(p))}"))')
    label('F','HUANG-TAG',0,-4.5,1.45)
    label('F','CH592F   /   R1.2D',0,-6.6,.78)
    label('F','PZ1   C56374388',0,-8.4,.74)
    label('F','U1',-3.54,1.78)
    mark(-5.02,7.36,.18)
    label('F','PZ+',6.40,-.37,.76)
    label('F','PZ-',11.94,-5.92,.76)
    for idx,y in zip((1,2,7,8),(2.0,.5,-1.,-2.5)):
        label('F','C'+str(idx),-12.72 if y<0 else -13.00,y,.72,.62)
    label('F','C3',-9.53,5.25,.72)
    label('F','C4',.54,4.96,.70,.60)
    label('F','C5',-6.18,2.73,.70,.62)
    label('F','C6',2.30,5.04,.70,.6)
    label('F','C9',.04,8.48,.70,.60)
    label('F','C10',2.18,8.48,.70,.6)
    label('F','C11',4.60,8.48,.70,.6)
    label('F','L1',-6.52,6.96,.72)
    label('F','Y1',7.70,4.54,.75)
    mark(4.15,6.70,.14)
    label('F','L2',10.2,3.88,.8)
    label('F','R1',6.7,-1.57,.73)
    label('F','Q1',11.70,-4.60,.74)
    mark(8.62,-2.16,.14)
    label('F','D1',10.45,-9.10,.78)
    bar((11.41,-6.85),(11.41,-8.45))
    label('F','K',11.98,-9.06,.76)
    for x,y,txt in [(-9.64,5.42,'3V3'),(-9.12,3.28,'GND'),(9.26,6.20,'UDM'),
                    (9.26,4.20,'UDP'),(9.0,2.20,'BOOT')]:
        label('B',txt,x,y,.82)
    label('B','NO 5V!',-4.24,8.36,.96)
    label('B','-',.05,5.60,1.45)
    label('B','+',-10.55,.54,1.24)
    label('B','+',11.40,.22,1.24)
    label('B','CR2032    + OUT',0,-11.12,1.00)
    label('B','HUANG-TAG   /   R1.2D',0,-12.98,.72)
    return lines

def capacitor_fields(ref,y):
    voltage={'C1':6.3,'C2':6.3,'C7':6.3,'C8':6.3,'C3':10,'C4':25,'C5':25,'C9':16}.get(ref)
    return [('Dielectric','X7R' if ref=='C9' else 'X5R',y),('Rated voltage',f'{voltage}V',y)] if voltage else []


def layout(b):
    half=b.d["pcb"]["size_xy"]/2
    for p in b.pads.values():
        b.numbers.setdefault(pc_net(p),len(b.numbers))
    lines=['(kicad_pcb (version 20240108) (generator "huang_tag")',
           f'(general (thickness {b.d["pcb"]["thickness"]})) (paper "A4")',
           '(title_block (title "Huang-Tag  |  BLE locator") (rev "1.2D"))',
           f'''(layers (0 "F.Cu" signal) (31 "B.Cu" signal)
             (34 "B.Paste" user) (35 "F.Paste" user)
             (36 "B.SilkS" user "B.Silkscreen") (37 "F.SilkS" user "F.Silkscreen")
             (38 "B.Mask" user) (39 "F.Mask" user)
             (40 "Dwgs.User" user "User.Drawings") (44 "Edge.Cuts" user)
             (46 "B.CrtYd" user "B.Courtyard") (47 "F.CrtYd" user "F.Courtyard")
             (48 "B.Fab" user) (49 "F.Fab" user))
           (setup (pad_to_mask_clearance 0.025) (solder_mask_min_width 0.08)
             (aux_axis_origin {100-half:g} {100+half:g}) (grid_origin 100 100))''']
    lines += [net(b,n) for n in b.numbers]
    for i,seq in enumerate(edges(b.d)):
        mid = f'(mid {pt(seq[1])})' if len(seq)==3 else ''
        kind = 'arc' if mid else 'line'
        lines.append(f'(gr_{kind} (start {pt(seq[0])}) {mid} (end {pt(seq[-1])}) '
                     f'(stroke (width 0.05) (type solid)) (layer "Edge.Cuts") (uuid "{uid("edge/"+str(i))}"))')
    lines += [footprint(b,p) for p in b.parts.values()]
    lines += silk()
    for i,t in enumerate(b.tracks):
        if t.net=='RF_FEED' and t.start!=b.pads['C6.2'].pos:
            continue
        lines.append(f'(segment (start {pt(t.start)}) (end {pt(t.end)}) (width {t.width}) '
                     f'(layer "{t.layer}") (net {b.numbers[t.net]}) (uuid "{uid("trace/"+str(i))}"))')
    for i,v in enumerate(b.vias):
        lines.append(f'(via (at {pt(v.pos)}) (size {v.diameter}) (drill {v.drill}) '
                     f'(layers "F.Cu" "B.Cu") (net {b.numbers[v.net]}) (uuid "{uid("via/"+str(i))}"))')
    plane='(polygon (pts '+' '.join(f'(xy {pt(pair)})' for pair in ground_contour(b.d))+'))'
    def polygon(top,bottom):
        return f'(polygon (pts (xy 85 {100-top}) (xy 115 {100-top}) (xy 115 {100-bottom}) (xy 85 {100-bottom})))'
    for side in (F,B):
        lines.append(f'''(zone (net {b.numbers["GND"]}) (net_name "GND") (layer "{side}")
         (uuid "{uid("pour/"+side)}") (name "Return plane {side}") (hatch edge 0.5)
         (connect_pads yes (clearance 0.20)) (min_thickness 0.20)
         (fill yes (thermal_gap 0.25) (thermal_bridge_width 0.3) (island_removal_mode 0))
         {plane})''')
        # Front permits the three antenna sections. Any additional copper is rejected on readback.
        tracks = 'allowed' if side==F else 'not_allowed'
        lines.append(f'''(zone (net 0) (net_name "") (layer "{side}") (uuid "{uid("keepout/"+side)}")
         (name "IFA only {side}") (hatch edge 0.45)
         (connect_pads (clearance 0)) (min_thickness 0.15)
         (keepout (tracks {tracks}) (vias not_allowed) (pads {tracks}) (copperpour not_allowed) (footprints {tracks}))
         {polygon(15,7.8)})''')
    return '\n  '.join(lines)+'\n)\n'

# Symbols use Cartesian local coordinates. KiCad sheet coordinates increase downward.
U1_NAMES = ('PA11/X32KO PA10/X32KI VDCID VSW VIO33 PA8 PA9 PB15 PB14 PB13 PB12 '
            'PB11/UD+ PB10/UD- PB7 PB4 PB23/RST PB22/BOOT X32MO X32MI VINTA ANT VDCIA '
            'PA4 PA5 PA15 PA14 PA13 PA12/PWM4 EP/GND').split()

def symbol_spec(ref):
    """Name, pin list, graphics and reference height."""
    kind = {'U1':'CH592F','Y1':'Quartz4','Q1':'NMOS','D1':'Zener','BT1':'Cell_Clip',
            'NT1':'IFA_Short','C6':'RF_Jumper'}.get(ref,ref.rstrip('0123456789'))
    pins,graphics=[],[]
    stroke='(stroke (width 0.254) (type default)) (fill (type none))'
    def path(*vertices):
        pts=' '.join(f'(xy {pair(*p)})' for p in vertices)
        graphics.append(f'(polyline (pts {pts}) {stroke})')
    def pin(i,x,y,angle=0,name='~',typ='passive',length=2.54):
        pins.append((str(i),name,x,y,angle,typ,length))
    height=3.81
    if ref=='U1':
        height=39.37
        graphics.append('(rectangle (start -17.78 35.56) (end 17.78 -35.56) '
                        '(stroke (width 0.30) (type default)) (fill (type background)))')
        for i,name in enumerate(U1_NAMES[:28],1):
            onleft = i<=14
            y = 33.02 - 5.08*(i-1 if onleft else 28-i)
            typ = {3:'passive',4:'power_out',5:'power_in',18:'output',19:'input',
                   20:'power_out',22:'passive',28:'output'}.get(i,'bidirectional')
            pin(i,-20.32 if onleft else 20.32,y,0 if onleft else 180,name,typ)
        pin(29,0,-38.1,90,'EP/GND','power_in')
    elif ref in ('Q1','BT1','Y1'):
        height=6.35
        if ref=='Y1':
            for i,x,y,angle in [(1,-6.35,0,0),(2,0,-5.08,90),(3,6.35,0,180),(4,0,5.08,270)]:
                pin(i,x,y,angle)
            for k in (-1,1):
                path((k*3.81,0),(k*1.91,0))
                path((k*1.91,-1.65),(k*1.91,1.65))
                path((-1.3,k*2.54),(1.3,k*2.54))
            path((-1,-1.4),(1,-1.4),(1,1.4),(-1,1.4),(-1,-1.4))
        elif ref=='Q1':
            pin(1,-6.35,0,0,'G','input')
            pin(2,6.35,-2.54,180,'S')
            pin(3,6.35,2.54,180,'D')
            path((-3.81,0),(-1.27,0))
            path((-1.27,-2.9),(-1.27,2.9))
            for y in (-2.54,0,2.54):
                path((0,y-.7),(0,y+.7))
                path((0,y),(3.81 if y else 2.54,y))
            path((2.54,-2.54),(2.54,0))
            path((1.4,.63),(.25,0),(1.4,-.63))
        else:
            pin(1,-6.35,2.54,0,'+L','power_out')
            pin(2,-6.35,-2.54,0,'+R')
            pin(3,6.35,0,180,'-','power_out')
            path((-3.81,2.54),(-2.54,2.54),(-2.54,-2.54),(-3.81,-2.54))
            path((-2.54,0),(-.7,0))
            path((-.7,-3.1),(-.7,3.1))
            path((.7,-1.45),(.7,1.45))
            path((.7,0),(3.81,0))
            path((-2,3.9),(-1,3.9))
            path((-1.5,3.4),(-1.5,4.4))
    elif ref=='PZ1':
        height=5.08
        pin(1,-10.16,0,0,'PZ+',length=3.81)
        pin(2,10.16,0,180,'PZ-',length=3.81)
        path((-6.35,0),(-5.08,0),(-5.08,1.02),(-3.3,1.02))
        path((6.35,0),(5.72,0),(5.72,-3.3),(-5.08,-3.3),(-5.08,-1.02),(-3.3,-1.02))
        path((-3.3,-1.5),(-1.5,-1.5),(-1.5,1.5),(-3.3,1.5),(-3.3,-1.5))
        path((-1.5,-1.4),(.76,-2.92),(.76,2.92),(-1.5,1.4))
        for i in range(3):
            px=1.5+i*1.04
            dy=.9+i*.65
            graphics.append(f'(arc (start {px} {-dy}) (mid {px+.55} 0) (end {px} {dy}) {stroke})')
        path((-7.95,1.8),(-6.7,1.8))
        path((-7.325,1.175),(-7.325,2.425))
        path((6.7,1.8),(7.95,1.8))
    elif ref.startswith('TP'):
        height=2.54
        pin(1,-2.54,0)
        graphics.append('(circle (center 0.7 0) (radius 0.7) '+stroke+')')
    else:
        pin(1,-5.08,0,0,'K' if kind=='Zener' else '~')
        pin(2,5.08,0,180,'A' if kind=='Zener' else '~')
        if kind=='C':
            for sign in (-1,1):
                path((sign*2.54,0),(sign*.58,0))
                path((sign*.58,-1.86),(sign*.58,1.86))
        elif kind=='L':
            for i in range(4):
                x=-2.54+i*1.27
                graphics.append(f'(arc (start {x} 0) (mid {x+.635} .635) (end {x+1.27} 0) {stroke})')
        elif kind=='Zener':
            path((-2.54,0),(2.54,0))
            path((-1.52,0),(1.52,1.8),(1.52,-1.8),(-1.52,0))
            path((-.76,2.3),(-1.52,1.8),(-1.52,-1.8),(-2.28,-2.3))
        elif kind=='IFA_Short':
            path((-2.54,0),(2.54,0))
            path((0,0),(0,2.54),(2.54,2.54))
        else:
            path((-2.54,1),(2.54,1),(2.54,-1),(-2.54,-1),(-2.54,1))
    return kind,pins,graphics,height

def symbol_library(ref, embedded):
    kind,pins,graphics,height = symbol_spec(ref)
    prefix=ref.rstrip('0123456789')
    name = ('HuangTag:' if embedded else '')+kind
    hidden = '' if ref=='U1' else ' hide'
    bom = 'yes' if ref in PARTS or ref=='PZ1' else 'no'
    lines=[f'(symbol "{name}" (pin_names (offset 1.016){hidden}) (in_bom {bom}) (on_board yes)',
           f'(property "Reference" "{prefix}" (at 0 {height} 0) {FONT})',
           f'(property "Value" "{kind}" (at 0 {-height} 0) {FONT})',
           f'(symbol "{kind}_0_1"', *graphics, ')',f'(symbol "{kind}_1_1"']
    for i,label,x,y,angle,typ,length in pins:
        lines.append(f'(pin {typ} line (at {pair(x,y)} {angle}) (length {length}) '
                     f'(name "{label}" (effects (font (size 1.016 1.016)))) '
                     f'(number "{i}" (effects (font (size 1.016 1.016)))))')
    return '\n    '.join(lines)+'))'

# Locations in units of 1.27 mm. Every electrical pin lands on the schematic grid.
LOC = {'U1':(49,59),'BT1':(124,28),'L1':(124,50),'C1':(161,28),'C2':(197,28),'C7':(197,39),'C8':(124,40),
       'C3':(152,50),'C4':(180,50),'C5':(161,39),'C9':(208,50),'Y1':(124,74),'C6':(161,70),
       'C10':(161,81),'C11':(197,81),
       'NT1':(197,70),'L2':(124,101),'Q1':(161,101),'D1':(197,101),'R1':(124,114),
       'PZ1':(178,114),'TP1':(25,120),'TP2':(48,120),
       'TP3':(72,120),'TP4':(25,133),'TP5':(48,133)}

def schematic(b, refs):
    lines = ['(kicad_sch (version 20231120) (generator "huang_tag")',f'(uuid "{ROOT_ID}") (paper "A4")',
             '(title_block (title "Huang-Tag   /   BLE locator") (rev "1.2D") (comment 1 "CH592F    |    CR2032    |    2 layers    |    0.60 mm"))',
             '(lib_symbols', *[symbol_library(r,True) for r in refs],')']
    def text(s,x,y,h=1.5):
        lines.append(f'(text "{s}" (exclude_from_sim no) (at {x} {y} 0) '
                     f'(effects (font (size {h} {h}) (thickness 0.22)) (justify left)) (uuid "{uid("note/"+s)}"))')
    def line(x,y,end):
        lines.append(f'(polyline (pts (xy {x} {y}) (xy {end} {y})) (stroke (width 0.30) (type default)) '
                     f'(fill (type none)) (uuid "{uid("rule/"+str(x)+"/"+str(y))}"))')
    for x,y,end,title in [(16,20,111,'01    CH592F    /    CORE'),(16,135,111,'02    USB ISP    /    REAR CONTACTS'),
                          (128,20,281,'03    3 V POWER    /    DC-DC'),(128,77,281,'04    32 MHz    /    RADIO'),
                          (128,114,281,'05    PIEZO    /    LOW-SIDE SWITCH')]:
        text(title,x,y,2.05)
        line(x,y+3,end)
    text('BATTERY ONLY   /   NO 5 V',16,184,1.7)
    text('Pull BOOT low before power-up. Remove the coin cell for external power.',16,189,1.08)
    text('C6 = 0R   /   C10, C11 = DNP   /   NT1 = IFA short   /   Y1 = 32 MHz, CL 12 pF, ESR <= 30 ohm',128,110,1.16)
    text('PZ1   FUET FT-15T-6.0A1-26   /   C56374388   /   RED 1 (+)   BLACK 2 (-)   /   HAND WIRE',128,155,1.24)
    text('6 kHz free disc    /    4 kHz drive, 4 us on    /    Check Vpp and installed SPL on first article.',128,159,1.20)
    text('EP = GND    /    4 x 0.30 mm vias     |     VDCID and VDCIA share VDC_BUS.',16,126,1.22)
    for part in b.parts.values():
        ref = part.ref
        x,y = [s*1.27 for s in LOC[ref]]
        kind,pins,_,h=symbol_spec(ref)
        bom = 'yes' if part.code else 'no'
        dnp = 'yes' if ref in ('C10','C11') else 'no'
        lines.extend([f'(symbol (lib_id "HuangTag:{kind}") (at {pair(x,y)} 0) (unit 1)',
                      f'(in_bom {bom}) (on_board yes) (dnp {dnp}) (uuid "{uid("symbol/"+ref)}")'])
        for name,value,ty in [('Reference',ref,y-h),('Value',part.value,y+h if ref!='U1' else y-h-2.54),
                              ('Footprint','HuangTag:'+part.fp,y),('LCSC',part.code,y),*capacitor_fields(ref,y),*sourcing(b,ref,y)]:
            effects = FONT if name in ('Reference','Value') else '(effects (font (size 1 1)) hide)'
            lines.append(f'(property "{name}" "{value}" (at {pair(x-11.43 if ref=='Y1' else x,ty)} 0) {effects})')
        for pin,*_ in pins:
            lines.append(f'(pin "{pin}" (uuid "{uid(ref+"/pin/"+pin)}"))')
        lines.append(f'(instances (project "{PROJECT}" (path "/{ROOT_ID}" (reference "{ref}") (unit 1)))))')
        for pin,_,dx,dy,angle,*_ in pins:
            key = ref+'.'+pin
            pad = b.pads[key]
            loc = pair(x+dx,y-dy)
            if not pad.net:
                lines.append(f'(no_connect (at {loc}) (uuid "{uid("NC/"+key)}"))')
                continue
            farx,fary = rotate(-3.81,0,angle)
            if ref=='Y1' and pin in ('2','4'):
                angle = 180
                farx,fary = 3.81,0
            tip = pair(x+dx+farx,y-dy-fary)
            lines.append(f'(wire (pts (xy {loc}) (xy {tip})) (stroke (width 0) (type default)) (uuid "{uid("w/"+key)}"))')
            orient = (angle+180)%360
            align = 'right' if orient in (180,270) else 'left'
            lines.append(f'(global_label "{pad.net}" (shape bidirectional) (at {tip} {orient}) '
                         f'(effects (font (size 1.016 1.016)) (justify {align})) (uuid "{uid("label/"+key)}"))')
    lines.append('(sheet_instances (path "/" (page "1"))))')
    return '\n  '.join(lines)+'\n'

def write_project(b):
    from shutil import copyfile
    model='HuangTag_PZ1_D15_Wired.step'
    copyfile(HERE.parents[1]/'3D/output'/model, HERE/model)
    pretty = HERE/'HuangTag.pretty'
    pretty.mkdir(exist_ok=True)
    refs = {}
    footprints = {}
    for p in b.parts.values():
        refs.setdefault(symbol_spec(p.ref)[0],p.ref)
        fp = footprint(b,p,True)
        check(footprints.setdefault(p.fp,fp)==fp, 'Inconsistent library footprint '+p.fp)
    for name, fp in footprints.items():
        (pretty/(name+'.kicad_mod')).write_text(fp+'\n',encoding='utf8')
    lib = ['(kicad_symbol_lib (version 20231120) (generator "huang_tag")']
    lib.extend(symbol_library(r,False) for r in refs.values())
    (HERE/'HuangTag.kicad_sym').write_text('\n'.join(lib)+'\n)\n',encoding='utf8')
    for tab,ext in [('sym','kicad_sym'),('fp','pretty')]:
        (HERE/(tab+'-lib-table')).write_text(
            '('+tab+'_lib_table (version 7)\n  (lib (name "HuangTag")(type "KiCad")'
            '(uri "$'+'{KIPRJMOD}/HuangTag.'+ext+'")(options "")(descr "Huang-Tag"))\n)\n',encoding='utf8')
    for ext,data in [('pro',project()),('sch',schematic(b,refs.values())),('pcb',layout(b))]:
        (HERE/('huang_tag.kicad_'+ext)).write_text(data,encoding='utf8')

if __name__ == '__main__':
    from generate_kicad_and_jlcpcb import main
    main()
