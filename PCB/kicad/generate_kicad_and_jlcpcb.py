#!/usr/bin/env python3
"""Build the editable Huang-Tag and its manufacturing files from one routed model.

Use board coordinates in mm (+Y north). The fabrication origin is the SW corner
of the 28 mm bounding square. Do not change 3D/source/dimensions.json in this script.
"""
from __future__ import annotations

import argparse
import csv
import json
import math
import os
from pathlib import Path
import shutil
import subprocess
import uuid
import zipfile
from collections import defaultdict
from dataclasses import dataclass

from shapely.geometry import LineString, Point, box

HERE = Path(__file__).resolve().parent
CAD = HERE.parents[1] / '3D' / 'source'
OUT = HERE.parent / 'jlcpcb'
WORK = HERE / '.work'
F, B = 'F.Cu', 'B.Cu'
CLR = 0.15
EDGE = 0.30

# name, value, footprint, rotation w.r.t. the pick-and-place library, not the body drawing
PARTS = {
    'U1': ('U1_CH592F', 'CH592F', 'VQFN28_4x4_P0.4_EP2.6', 270),
    'Y1': ('Y1_32MHz_3225', '32MHz 12pF ESR30', 'Crystal_3225_4P', 270),
    'L1': ('L1_10uH_0603', '10uH', 'L_0603', 0),
    'L2': ('L2_100uH_3012', '100uH FNR3012S', 'L_FNR3012S', 90),
    'Q1': ('Q1_AO3400A', 'AO3400A', 'SOT-23', 180),
    'D1': ('D1_BZT52C22', 'BZT52C22 22V', 'SOD-123', 180),
    'R1': ('R1_100k_0402', '100k', 'R_0402', 0),
    'C1': ('C1_22uF_0603', '22uF 6.3V', 'C_0603', 0),
    'C2': ('C2_22uF_0603', '22uF 6.3V', 'C_0603', 0),
    'C7': ('C7_22uF_0603', '22uF 6.3V', 'C_0603', 0),
    'C8': ('C8_22uF_0603', '22uF 6.3V', 'C_0603', 0),
    'C3': ('C3_4u7_0402', '4.7uF', 'C_0402', 0),
    'C4': ('C4_1uF_0402', '1uF', 'C_0402', 0),
    'C5': ('C5_1uF_0402', '1uF', 'C_0402', 90),
    'C6': ('C6_RF0R_0402', '0R', 'R_0402', 0),
    'C9': ('C9_VDCIA_100nF_0402', '100nF 16V X7R', 'C_0402', 0),
    'C10': ('C10_RF_DNP_0402', 'DNP', 'C_0402_DNP', 180),
    'C11': ('C11_RF_DNP_0402', 'DNP', 'C_0402_DNP', 0),
    'BT1': (None, 'MY-2032-16', 'MY-2032-16', 0),
}

def dimensions():
    d = json.loads((CAD / 'dimensions.json').read_text(encoding='utf-8-sig'))
    return d

def uid(s):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, 'huang-tag.local/pcb/' + s))

def check(ok, msg):
    if not ok:
        raise ValueError(msg)

ORIGIN = dimensions()["pcb"]["size_xy"]/2

def xy(x, y):
    return round(x + ORIGIN,5), round(y + ORIGIN,5)

def rotate(x, y, angle):
    return [(x, y), (-y, x), (-x, -y), (y, -x)][int(angle % 360 // 90)]

@dataclass(frozen=True)
class Part:
    ref: str
    value: str
    fp: str
    pos: tuple
    layer: str = F
    angle: int = 0
    code: str = ''

    @property
    def smt(self):
        return bool(self.code) and self.ref != 'PZ1'

@dataclass(frozen=True)
class Pad:
    ref: str
    pin: str
    pos: tuple
    w: float
    h: float
    net: str
    layer: str
    circle: bool = False
    paste: bool = True
    mask: bool = True

    @property
    def label(self):
        return self.ref + '.' + self.pin

    def shape(self):
        x, y = self.pos
        if self.circle:
            return Point(x, y).buffer(self.w / 2, quad_segs=96)
        return box(x-self.w/2, y-self.h/2, x+self.w/2, y+self.h/2)

@dataclass(frozen=True)
class Trace:
    net: str
    layer: str
    width: float
    start: tuple
    end: tuple

    def shape(self):
        return LineString([self.start, self.end]).buffer(self.width/2, quad_segs=48)

@dataclass(frozen=True)
class Via:
    net: str
    pos: tuple
    diameter: float
    drill: float

    def shape(self):
        return Point(self.pos).buffer(self.diameter / 2, quad_segs=48)

class Board:
    def __init__(self, d):
        self.d, self.parts, self.pads, self.tracks, self.vias = d, {}, {}, [], []
        self.outline = outline(d)
        self.keepout = box(-15, d['pcb']['antenna_keepout']['y_min'], 15, 15)
        a = d['acoustics_piezo']
        self.disc = Point(a['center_x'], a['center_y']).buffer(a['ring_outer_diameter']/2, quad_segs=128)
        with (HERE/'bom.csv').open(encoding='utf-8-sig') as f:
            codes = {r['Designator']:r['LCSC_Part'] for r in csv.DictReader(f)}
        self.bat = bat = d['battery_cr2032']
        for ref, (k, value, fp, angle) in PARTS.items():
            c = d['components_top'][k] if k else None
            loc = (c['x'], c['y']) if c else (bat['center_x'], bat['center_y'])
            code = codes[ref]
            self.parts[ref] = Part(ref, value, fp, loc, F if c else B, angle, code)
        from check_selection import check_bom,read
        self.selection = check_bom(read())
        self.make_pads()
        self.route()
        self.nets = sorted({p.net for p in self.pads.values() if p.net})
        self.numbers = {n:i for i,n in enumerate(['']+self.nets)}

    def pad(self, ref, pin, net, dx, dy, w, h, circle=False, paste=True, mask=True):
        part = self.parts[ref]
        x, y = part.pos
        a,b = rotate(dx, dy, part.angle)
        if part.angle % 180:
            w,h = h,w
        p = Pad(ref, str(pin), (round(x+a,5),round(y+b,5)), w, h, net, part.layer, circle, paste, mask)
        check(p.label not in self.pads, 'Duplicate '+p.label)
        self.pads[p.label] = p

    def make_pads(self):
        nets = {3:'VDC_BUS', 4:'VSW', 5:'VBAT', 12:'USB_DP', 13:'USB_DM', 17:'BOOT',
                18:'X32MO', 19:'X32MI', 20:'VINTA', 21:'RF_ANT', 22:'VDC_BUS', 28:'PWM_BUZ'}
        for i in range(7):
            u = round(-1.2 + i*.4, 2)
            for side,(x,y,w,h) in enumerate([(u,-1.975,.20,.70),(1.975,u,.70,.20),
                                           (-u,1.975,.20,.70),(-1.975,-u,.70,.20)]):
                pin = i+1+side*7
                self.pad('U1', pin, nets.get(pin,''), x, y, w, h)
        self.pad('U1',29,'GND',0,0,2.6,2.6,paste=False) # nine F.Paste apertures
        # The crystal's active electrodes are diagonally opposite.
        for i,(a,b,n) in enumerate([(-1,-1,'X32MI'),(1,-1,'GND'),(1,1,'X32MO'),(-1,1,'GND')],1):
            self.pad('Y1', i, n, a*1.15, b*.95, 1.30, 1.10)
        for i,(x,y,n) in enumerate([(1.05,-.95,'PWM_BUZ'), (1.05,.95,'GND'),(-1.05,0,'PZ_SW')],1):
            self.pad('Q1', i, n, x, y, 1.0, .65)
        # F=0.8, G=1.5, H=2.7 in the FNR3012S manufacturer's land pattern
        self.pad('L2',1,'PZ_SW',0,1.15,2.7,.8)
        self.pad('L2',2,'VBAT',0,-1.15,2.7,.8)
        for ref,pitch,w,h,n1,n2 in [
            ('L1',1.5,.8,.9,'VDC_BUS','VSW'), ('D1',3.3,1.0,1.2,'PZ_SW','GND'),
            *((ref,1.50,.80,.90,'VBAT','GND') for ref in ('C1','C2','C7','C8')),
            ('C3',.84,.50,.54,'VDC_BUS','GND'), ('C4',.84,.50,.54,'VINTA','GND'),
            ('C5',.84,.50,.54,'GND','VBAT'), ('C6',.86,.56,.54,'RF_ANT','RF_FEED'),
            ('C9',.84,.50,.54,'VDC_BUS','GND'),
            ('R1',.86,.56,.54,'GND','PWM_BUZ')]:
            self.pad(ref,1,n1,-pitch/2,0,w,h)
            self.pad(ref,2,n2, pitch/2,0,w,h)
        for ref, node in [('C10','RF_ANT'),('C11','RF_FEED')]:
            self.pad(ref,1,node,-.42,0,.50,.54,paste=False)
            self.pad(ref,2,'GND',.42,0,.50,.54,paste=False)
        # Both sides of the clip are +. Its bare return contact is not stencil printed.
        span=self.bat['clip_pad_span_x']/2
        for pin,x,h in [(1,span,self.bat['clip_right_height']),(2,-span,self.bat['clip_pad_height'])]:
            self.pad('BT1',pin,'VBAT',x,0,self.bat['clip_pad_width'],h)
        diameter = self.bat['neg_pad_diameter']
        self.pad('BT1',3,'GND',0,0,diameter,diameter,True,False)
        a = self.d['acoustics_piezo']
        location = (a['center_x'],a['center_y'])
        self.parts['PZ1'] = Part('PZ1',a['part_number'],self.selection['PZ1']['land'],location,code=a['lcsc'])
        for i,(suffix,net) in enumerate([('POS','PZ_SW'),('NEG','GND')],1):
            c = self.d['components_top']['PZ_PAD_'+suffix]
            self.pad('PZ1',i,net,c['x']-location[0],c['y']-location[1],1.5,1.5,paste=False)
        tp_nets = {'3V3':'VBAT','GND':'GND','UDM':'USB_DM','UDP':'USB_DP','BOOT':'BOOT'}
        for i,t in enumerate(self.d['isp_test_pads_bottom'],1):
            ref, label = 'TP'+str(i), t['name'].removeprefix('TP_')
            self.parts[ref] = Part(ref,label,'ISP_1.2',(t['x'],t['y']),B)
            self.pad(ref,1,tp_nets[label],0,0,t['d'],t['d'],True,False)
        # A real covered net tie. The footprint's copper bridge is the only permitted DC link.
        self.parts['NT1'] = Part('NT1','IFA short','IFA_Tie',(6.52,7.25))
        self.pad('NT1',1,'RF_FEED',0,.36,.55,.24,False,False,False)
        self.pad('NT1',2,'GND',0,-.36,.55,.24,False,False,False)

    def route(self):
        def tr(n, layer, width, *pts):
            seq = []
            for p in pts:
                if isinstance(p,str):
                    pad = self.pads[p]
                    check(pad.net == n and pad.layer == layer, 'Routing error '+p)
                    p = pad.pos
                seq.append(p)
            for a,b in zip(seq,seq[1:]):
                check(a!=b,'Zero segment '+n)
                self.tracks.append(Trace(n,layer,width,a,b))

        def via(net,x,y,diameter=.60,drill=.30):
            self.vias.append(Via(net,(x,y),diameter,drill))
            return x,y

        g = 'GND'
        # Keep the original IFA geometry and feed/short separation. C10 and C11
        # are removable shunt footprints: RF-side lands touch the feed directly.
        tr('RF_ANT',F,.20,'U1.21',(-.27,6.6),(-.18,6.69))
        tr('RF_ANT',F,.32,(-.18,6.69),'C6.1')
        tr('RF_ANT',F,.35,'C6.1','C10.1')
        tr('RF_FEED',F,.45,'C6.2',(3.39,12.35))
        tr('RF_FEED',F,.55,'NT1.1',(6.52,12.35),(3.39,12.35),(-9.8,12.35),(-9.8,10.05),(-7.1,10.05))
        tr(g,F,.48,'NT1.2',via(g,7.2,6.89))
        tr(g,F,.30,'C10.2',via(g,1.10,7.40),'C9.2')
        tr(g,F,.30,'C11.2',via(g,4.90,7.38))
        # Pin 22 shares the power node with pin 3, with a direct top-layer
        # bypass and a separate power tap. No change of layer before C9.
        tr('VSW',F,.20,'U1.4',(-5.53,5.4),(-5.73,5.6),'L1.2')
        tr('VDC_BUS',F,.20,'U1.3',(-5.32,5.8),(-5.32,6.06),(-5.59,6.33),(-7.85,6.33))
        tr('VDC_BUS',F,.30,'L1.1',(-7.85,6.33),via('VDC_BUS',-8.66,6.33))
        tr('VDC_BUS',F,.30,'L1.1',(-8.32,5.13),'C3.1')
        tr('VDC_BUS',B,.26,(-8.66,6.33),(-8.28,6.71),(-6.64,6.71),(-5.80,7.55),(-5.12,7.55),(-4.28,6.71),(-1.62,6.71),via('VDC_BUS',-.97,7.36))
        tr('VDC_BUS',F,.20,'U1.22',(-.97,7.36),'C9.1')
        tr('VINTA',F,.2,'U1.20',(.36,6.20),'C4.1')
        # XTM 3225, crystal diagonal is 1/3 and case terminals are 2/4.
        tr('X32MI',F,.18,'U1.19',(-.13,5.80),(.15,5.52),(1.30,5.52),(1.36,5.46),'Y1.1')
        tr('X32MO',F,.18,'U1.18',(-.22,5.4),(.13,5.05),(1.6,5.05),(2.34,4.31),(5.14,4.31),(5.81,3.64),'Y1.3')
        tr('BOOT',F,.18,'U1.17',(-.31,5.0),(.21,4.48),via('BOOT',.21,4.15))
        tr('BOOT',B,.20,(.21,4.15),(2.50,4.15),(6.13,.52),(9.92,.52),'TP5.1')
        # Full-speed USB. Keep vias outside the exposed cell contact.
        tr('USB_DM',F,.18,'U1.13',(-1.90,3.00),(-1.13,2.23),(6.45,2.23),via('USB_DM',6.95,2.73))
        tr('USB_DP',F,.18,'U1.12',(-2.30,2.91),(-1.18,1.79),(5.96,1.79),via('USB_DP',6.08,1.67))
        tr('USB_DM',B,.18,(6.95,2.73),(9.45,5.23),(10.63,5.23),'TP3.1')
        tr('USB_DP',B,.18,(6.08,1.67),(6.82,1.67),(9.35,4.2),'TP4.1')
        # Move the fast gate edges away from the antenna. Cross the power fanout
        # near its tip and return to the front before reaching the cell contact.
        tr('PWM_BUZ',F,.18,'U1.28',(-5.025,7.375),via('PWM_BUZ',-5.46,6.94))
        tr('PWM_BUZ',B,.18,(-5.46,6.94),(-4.46,5.94),via('PWM_BUZ',-4.46,2.98))
        tr('PWM_BUZ',F,.18,(-4.46,2.98),(-1.38,-.10),(7.88,-.10),(8.12,-.34),(8.12,-.43),
           (8.52,-.43),(8.90,-.81),'R1.2',(9.75,-1.77),'Q1.1')
        # Local reservoir and a low-resistance perimeter connection between the two clip tabs.
        tr('VBAT',B,.65,'BT1.2',(-11.45,-8.0),(-8.05,-11.4),(8.05,-11.4),(11.45,-8.0),'BT1.1')
        tr('VBAT',B,.60,'BT1.2',(-11.45,.09),via('VBAT',-11.95,.59,.70,.35))
        tr('VBAT',B,.36,(-11.95,.59),(-12.6,1.24),(-12.6,4.8),'TP1.1')
        tr('VBAT',F,.55,'C8.1','C7.1','C2.1','C1.1')
        tr('VBAT',F,.55,(-11.95,.59),(-11.09,.59),'C2.1')
        tr('VBAT',F,.38,'C1.1',(-11,2.72),(-10.65,3.07),(-8.48,3.07),(-8.13,2.72),(-7.12,2.72),(-6.74,3.10),(-6.74,4.34),(-6.46,4.62),'C5.2')
        tr('VBAT',F,.20,'C5.2',(-5.73,4.62),(-5.35,5.0),'U1.5')
        tr('VBAT',B,.55,'BT1.1',(12.51,-2.14),via('VBAT',12.51,.60,.70,.35))
        tr('VBAT',F,.50,(12.51,.60),(11.51,1.60),'L2.2')
        tr('PZ_SW',F,.5,'PZ1.1',(8.69,1.24),'L2.1')
        tr('PZ_SW',F,.5,'L2.1',(9.05,.27),(9.54,-.22),(11.42,-.22),(11.85,-.65),'Q1.3',
           (12.43,-3.38),'D1.1')
        # Explicit return paths. Additional ground copper is flooded on both sides by KiCad.
        for x in (-3.17,-2.23):
            for y in (4.93,5.87):
                via(g,x,y)
        tr(g,F,.24,'C3.2',via(g,-7.48,3.54))
        tr(g,F,.24,'C5.1',(-5.63,3.78),via(g,-5.32,3.47))
        tr(g,F,.24,'C4.2',via(g,1.93,6.06))
        tr(g,F,.24,'Y1.4',via(g,6.83,5.46))
        tr(g,F,.24,'Y1.2',(2.42,3.16),via(g,2.28,3.30))
        tr(g,F,.48,'C1.2','C2.2','C7.2','C8.2')
        tr(g,F,.45,'C1.2',via(g,-8.55,2.0))
        tr(g,F,.45,'C8.2',via(g,-8.55,-2.5))
        via(g,-10.85,4.65)
        tr(g,F,.28,'R1.1',(8.04,-2.4),(8.88,-3.24),via(g,8.88,-3.75),'Q1.2')
        # Wired PZ1 returns at the source without crossing the Zener body.
        tr(g,F,.52,'Q1.2','PZ1.2',(9.13,-6.12),'D1.2')
        for x,y in [(-10,7.2),(-7.70,7.34),(-9.78,4.28),(-8.82,-5.3),
                    (-8.45,-8.45),(8.45,-8.45),(8.68,-5.25),(10.3,7.18),(8.23,7.18),
                    (7.73,6.05)]:
            via(g,x,y)

def ground_contour(d):
    """Keep both pours clear of the two opposed perforations, even on a single unit."""
    s=d['smt_panel']
    x=d['pcb']['size_xy']/2-s['ground_relief_depth']
    lo=s['tab_y_abs']-s['ground_relief_half_height']
    hi=s['tab_y_abs']+s['ground_relief_half_height']
    return [(-15,7.72),(15,7.72),(15,hi),(x,hi),(x,lo),(15,lo),
            (15,-15),(-15,-15),(-15,-hi),(-x,-hi),(-x,-lo),(-15,-lo)]

def edges(d):
    """Lines and true three-point arcs; a positive Y coordinate points up."""
    pcb = d['pcb']
    h, r = pcb['size_xy']/2, pcb['corner_radius']
    t, q = h-r, h-r + r/math.sqrt(2)
    left, right = sorted(pcb['keying_notches'], key=lambda notch:notch['x'])
    a,b = left['y'], right['y']
    l,k = left['pcb_notch_radius'], right['pcb_notch_radius']
    return [
        ((-t,h),(t,h)), ((t,h),(q,q),(h,t)),
        ((h,t),(h,b+k)), ((h,b+k),(h-k,b),(h,b-k)), ((h,b-k),(h,-t)),
        ((h,-t),(q,-q),(t,-h)), ((t,-h),(-t,-h)), ((-t,-h),(-q,-q),(-h,-t)),
        ((-h,-t),(-h,a-l)), ((-h,a-l),(-h+l,a),(-h,a+l)), ((-h,a+l),(-h,t)),
        ((-h,t),(-q,q),(-t,h))]

def outline(d):
    pcb = d['pcb']
    h, r = pcb['size_xy']/2, pcb['corner_radius']
    shape = box(r-h,r-h,h-r,h-r).buffer(r,quad_segs=128)
    for a in pcb['keying_notches']:
        shape = shape.difference(Point(a['x'],a['y']).buffer(a['pcb_notch_radius'],quad_segs=96))
    return shape

def net_graph(objects, via_links):
    """Flood positive-area intersections only. Never inflate objects for continuity."""
    left = set(range(len(objects)))
    count = 0
    while left:
        count += 1
        stack = [left.pop()]
        while stack:
            n = stack.pop()
            name, layer, geom = objects[n]
            for other in list(left):
                key, face, shape = objects[other]
                if ((name == key and name in via_links) or
                    (face == layer and geom.intersects(shape) and geom.intersection(shape).area>1e-8)):
                    left.remove(other)
                    stack.append(other)
    return count

def verify_routing_and_drc(b):
    obj, group, errors = defaultdict(list), defaultdict(list), []
    def add(net,label,face,shape,antenna=False):
        obj[face].append((net,label,shape))
        group[net].append((label,face,shape))
        if not b.outline.buffer(-EDGE).covers(shape):
            errors.append('edge: '+label)
        if not antenna and b.keepout.intersects(shape):
            errors.append('RF zone: '+label)

    for p in b.pads.values():
        add(p.net or 'NC_'+p.label, p.label, p.layer, p.shape())
        if p.layer==F and b.disc.intersects(p.shape()):
            errors.append('piezo: '+p.label)
    for i,t in enumerate(b.tracks):
        add(t.net, f'{t.net} {t.start}->{t.end}', t.layer, t.shape(),t.net=='RF_FEED' and t.layer==F)
        check(t.width>=CLR, 'Thin trace')
    for i,v in enumerate(b.vias):
        check(v.diameter - v.drill >= .239 and v.drill>=.30,'Annular ring/drill')
        for face in (F,B):
            add(v.net,f'via {i} {v.pos}',face,v.shape())
        for pad in b.pads.values():
            if pad.mask and pad.label != 'U1.29' and pad.shape().distance(Point(v.pos)) < v.drill/2+.075:
                errors.append(f'via in exposed land {v.pos} {pad.label}')
    result = {}
    for layer, items in obj.items():
        minimum = (100,None,None)
        for i,(n,label,sh) in enumerate(items):
            for m,key,geom in items[i+1:]:
                if m==n:
                    continue
                dist = sh.distance(geom)
                minimum = min(minimum,(dist,label,key))
                if dist + 1e-8 < CLR:
                    errors.append(f'{layer} {label} / {key} = {dist:.4f} mm')
        result[layer]=[round(minimum[0],5),*minimum[1:]]
    check(len(b.nets)==14, b.nets)
    for n in b.nets:
        if n == 'GND':  # Checked with actual filled pours by KiCad and from the production Gerbers.
            continue
        count = net_graph(group[n],{label for label,_,_ in group[n] if label.startswith('via ')})
        if count != 1:
            errors.append(f'{n} has {count} islands before fill')
    check(not errors, '\n'.join(errors))
    print('Unfilled min. copper gaps:',result)
    return result

def assembly(b,folder):
    for both in (False,True):
        suffix = ('_BothSides' if both else '') + '.csv'
        groups = defaultdict(list)
        with (folder/('CPL_JLCPCB'+suffix)).open('w',encoding='utf8',newline='') as f:
            writer = csv.writer(f)
            writer.writerow(['Designator','Mid X','Mid Y','Layer','Rotation'])
            for p in b.parts.values():
                if not p.smt or (p.layer==B and not both):
                    continue
                groups[p.value,p.fp,p.code].append(p.ref)
                x,y = xy(*p.pos)
                writer.writerow([p.ref,f'{x:.4f}mm',f'{y:.4f}mm','Top' if p.layer==F else 'Bottom',p.angle])
        with (folder/('BOM_JLCPCB'+suffix)).open('w',encoding='utf8',newline='') as f:
            writer = csv.writer(f)
            writer.writerow(['Comment','Designator','Footprint','LCSC Part #'])
            for (value,fp,code),refs in groups.items():
                writer.writerow([value,','.join(refs),fp,code])

def package(folder,plot):
    names = {'gtl':'F_Cu','gbl':'B_Cu','gts':'F_Mask','gbs':'B_Mask','gto':'F_Silkscreen',
             'gbo':'B_Silkscreen','gtp':'F_Paste','gbp':'B_Paste','gm1':'Edge_Cuts','drl':'PTH'}
    gerbers=folder/'gerbers'
    gerbers.mkdir(parents=True,exist_ok=True)
    path=folder/'HuangTag_Gerber.zip'
    with zipfile.ZipFile(path,'w',compression=zipfile.ZIP_DEFLATED) as z:
        for ext,name in names.items():
            src, = list(plot.glob('*.'+ext))
            target=gerbers/('HuangTag-'+name+'.'+('gko' if ext=='gm1' else ext))
            shutil.copyfile(src,target)
            z.write(target,target.name)
    return path

def build(b,clearance):
    import tempfile
    from generate_kicad_project import write_project
    from verify_fabrication import verify
    from verify_assembly import main as check_fit
    from verify_kicad_archive import init_config, verify as check_archive
    init_config(WORK/'config')
    os.environ['KICAD_CONFIG_HOME'] = str(WORK/'config')
    cli = os.environ.get('KICAD_CLI') or shutil.which('kicad-cli')
    if not cli:
        for path in [WORK/'k8'/'bin',Path(os.getenv('ProgramFiles','C:/Program Files'))/'KiCad'/'8.0'/'bin']:
            if (path/'kicad-cli.exe').is_file():
                cli=str(path/'kicad-cli.exe')
                break
    check(cli,'Install KiCad 8 or set KICAD_CLI to its executable.')
    python = os.getenv('KICAD_PYTHON') or (str(Path(cli).with_name('python.exe')) if os.name=='nt' else '/usr/bin/python3')
    version = subprocess.check_output([cli,'version'],encoding='utf8').strip()
    check(version.startswith('8.'),'Use KiCad 8 to preserve KiCad 8 compatibility.')
    WORK.mkdir(exist_ok=True)
    OUT.mkdir(exist_ok=True)
    reports=HERE/'verification'
    reports.mkdir(exist_ok=True)
    check_fit()
    write_project(b)
    pcb,sch = 'huang_tag.kicad_pcb','huang_tag.kicad_sch'
    def run(*args):
        subprocess.run(args,cwd=HERE,check=True)
    env = os.environ.copy()
    env.pop('PYTHONPATH',None)
    subprocess.run([python,'-B','fill_board.py',pcb],cwd=HERE,env=env,check=True)
    run(cli,'sch','erc','--exit-code-violations','-o',reports/'erc.rpt',sch)
    run(cli,'pcb','drc','--schematic-parity','--all-track-errors','--exit-code-violations','-o',reports/'drc.rpt',pcb)
    run(cli,'sch','export','netlist','--format','kicadxml','-o',WORK/'nets.xml',sch)
    # Keep the exported net/pin data portable and omit workstation-specific paths.
    import xml.etree.ElementTree as ET
    nets=ET.parse(WORK/'nets.xml').find('nets')
    ET.ElementTree(nets).write(reports/'nets.xml',encoding='utf-8',xml_declaration=True)
    # Some CLI builds report export errors on stderr with exit status zero.
    with tempfile.TemporaryDirectory(dir=WORK) as td:
        pdf=Path(td)/'schematic.pdf'
        run(cli,'sch','export','pdf','-o',pdf,sch)
        check(pdf.is_file() and pdf.read_bytes().startswith(b'%PDF-'),'Missing schematic PDF')
        pdf.replace(reports/pdf.name)
    run(cli,'pcb','export','pos','--format','csv','--units','mm','--use-drill-file-origin',
        '-o',reports/'positions.csv',pcb)
    # A fresh staging area prevents mixing earlier layers with the new build.
    with tempfile.TemporaryDirectory(dir=WORK) as td:
        temp=Path(td)
        plot=temp/'plot'
        plot.mkdir()
        run(cli,'pcb','export','gerbers','-o',str(plot)+os.sep,'-l',
            'F.Cu,B.Cu,F.Silkscreen,B.Silkscreen,F.Mask,B.Mask,F.Paste,B.Paste,Edge.Cuts',
            '--use-drill-file-origin','--no-x2','--no-netlist','--disable-aperture-macros',pcb)
        run(cli,'pcb','export','drill','-o',str(plot)+os.sep,'--drill-origin','plot',
            '--excellon-units','mm',pcb)
        package(temp,plot)
        assembly(b,temp)
        verify(b,temp,clearance,version)
        for path in temp.iterdir():
            if path.name=='plot':
                continue
            if path.is_dir():
                shutil.copytree(path,OUT/path.name,dirs_exist_ok=True)
            else:
                shutil.copyfile(path,OUT/path.name)
    # Separate source archive for importing, never include it in the board-factory ZIP.
    source=[HERE/('huang_tag.kicad_'+s) for s in ['pro','pcb','sch']]
    source += [HERE/p for p in ['fp-lib-table','sym-lib-table','HuangTag.kicad_sym']]
    source += sorted({HERE/'HuangTag.pretty'/(part.fp+'.kicad_mod') for part in b.parts.values()})
    source += [HERE/'HuangTag_PZ1_D15_Wired.step']
    with zipfile.ZipFile(HERE/'HuangTag_KiCad8.zip','w',zipfile.ZIP_DEFLATED) as z:
        for src in source:
            z.write(src,src.relative_to(HERE).as_posix())
    check_archive(cli, publish=True)
    print('Verified and published',OUT)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--geometry-only',action='store_true',help='No export or KiCad calls')
    args=parser.parse_args()
    b=Board(dimensions())
    print(len(b.parts),'footprints,',len(b.nets),'functional nets,',len(b.vias),'vias')
    gaps=verify_routing_and_drc(b)
    if not args.geometry_only:
        build(b,gaps)

if __name__=='__main__':
    main()
