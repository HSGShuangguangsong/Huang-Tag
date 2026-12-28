"""Kinematic checks using horizontal sections of the exported meshes, in mm.

The printed detent is compliant. Its travel is estimated from actual swept
profiles, without assuming that an undeformed part can pass through a wall.
This is a geometry check, not a strength or torque simulation.
"""
from pathlib import Path
import json
import numpy as np
from shapely.affinity import rotate, translate
from shapely.geometry import Point, box
from shapely.ops import unary_union
from shell_model import TURN, CORNERS, point_at, require, SPLIT
from slim_profile import profile
D=profile()
HEIGHT=D["enclosure"]["total_height"]
from generate_cad_and_pcb_sync import mesh_section

OUT = Path(__file__).resolve().parents[1] / 'output'


def audit(folder):
    def front(z):
        return mesh_section(folder/'huang_tag_top_shell.stl',2,z,HEIGHT)
    def back(z):
        return mesh_section(folder/'huang_tag_bottom_shell.stl',2,z)
    battery=D["battery_cr2032"]
    coin=Point(battery["center_x"],battery["center_y"]).buffer(battery["diameter"]/2,quad_segs=256)
    # Include solder wings and the wider body envelope.
    wing=(battery["clip_pad_span_x"]+battery["clip_pad_width"])/2+battery["clip_pad_contact_allowance"]
    body=battery["clip_body_width_max"]/2
    height=battery["clip_body_depth_max"]/2
    clip=translate(box(-wing,-2.9,wing,2.9).union(box(-body,-height,body,height)),
                   xoff=battery['center_x'],yoff=battery['center_y'])
    # Profiles at the two critical changes in the fixed receiver. The lower
    # through opening is the narrowest path during axial insertion.
    lip,channel = front(3.17),front(3.96)
    levels = [SPLIT+.04,2.95,3.22,3.24,3.29,3.31,3.48,3.62,3.64,3.71,3.73,3.98,4.29,4.44,4.53,4.70]
    slices=[(z,back(z),front(z)) for z in levels]
    tips=[box(-1.6,13.3,1.6,15.3),box(-1.6,-15.3,1.6,-13.3)]
    tip_region=unary_union(tips)
    def turn(g,degree):
        return rotate(g,degree,origin=(0,0))
    # A single translation in Z must clear all of the insertion aperture.
    through=unary_union([front(z) for z in (2.61,3.01,3.21)])
    male=unary_union([m for z,m,h in slices])
    require(turn(male,-TURN).disjoint(through),'Obstructed at insertion')
    for wrong in [90,180,270]:
        require(turn(back(4.0).difference(tip_region),-TURN+wrong).intersects(lip),
                'Asymmetric lug failed to key orientation')
    drop=turn(back(4.0),-TURN).distance(through)
    # Reverse rotation is necessary for opening. Check all four corners after a
    # small axial pull. A positive area for each is a mechanical stop.
    locks=[]
    for a,_ in CORNERS:
        corner=Point(*point_at(17.45,a+TURN/2)).buffer(2.1)
        area=lip.intersection(back(3.88)).intersection(corner).area
        require(area>.54,'Missing retaining lip')
        locks.append(round(area,3))
    require(turn(back(3.97),.7).difference(turn(tip_region,.7)).intersects(channel),
            'Forward end stop missing')
    require(turn(back(3.97),-TURN-1.1).difference(turn(tip_region,-TURN-1.1)).intersects(lip),
            'Reverse end stop missing')
    # Flex travel envelope: invert the angular motion and solve the radial
    # displacement needed to clear the wall for each section of each tongue.
    travel=0.
    min_cell=min_clip=100
    samples=np.linspace(-TURN,0,51)
    history=np.zeros(len(samples))
    for z,male,female in slices:
        rigid=male.difference(tip_region)
        finger=[male.intersection(area) for area in tips]
        for index,a in enumerate(samples):
            wall=turn(female,-a)
            require(rigid.disjoint(wall),f'Hard interference {z} / {a}')
            for side,part in zip((1,-1),finger):
                if part.is_empty or not part.intersects(wall):
                    continue
                require(a not in (-TURN,0),'Detent preloaded at rest')
                low,high=0.,.19
                def flex(amount):
                    return translate(part,yoff=-side*amount)
                require(flex(high).disjoint(wall),f'Insufficient spring travel {a}')
                for _ in range(10):
                    mid=(low+high)/2
                    if flex(mid).intersects(wall):
                        low=mid
                    else:
                        high=mid
                history[index]=max(history[index],high)
                travel=max(travel,high)
    require(.12<travel<.18,'Detent has no engagement or excessive travel')
    # The stem has the smallest inner radius of any lug. The maximum inward
    # flex is conservatively applied to the entire tongue at every angle.
    moving=unary_union([male for _,male,_ in slices])
    worst=unary_union([moving.difference(tip_region)]+[
        translate(moving.intersection(p),yoff=-s*travel) for p,s in zip(tips,(1,-1))])
    for a in samples:
        m=turn(worst,a)
        min_cell=min(min_cell,m.distance(coin))
        min_clip=min(min_clip,m.distance(clip))
    require(min_cell>.20 and min_clip>.22,'Battery clearance')
    require(through.disjoint(coin) and through.disjoint(clip),'Static wall vs battery clip')
    require(back(2.15).difference(tip_region).disjoint(Point(0,0).buffer(14.55,quad_segs=96)),'Battery cavity')
    # Confirm the clip does not hit the shoulder or the roots below the seam.
    min_skirt = 100
    for z in (.81,1.35,1.61,1.85,2.20,2.48):
        ring=back(z)
        for a in samples:
            min_skirt=min(min_skirt,turn(ring,a).distance(clip))
    require(min_skirt>.20,'Clip vs rotating skirt')
    return dict(z_planes_mm=levels, sweep_deg=[-TURN,0], clip_to_skirt_min_mm=round(min_skirt,3),turn_samples=len(samples),z_sections=len(levels),
                rigid_collisions=0,wrong_orientations_blocked=3,angular_stops_checked=True,
                entry_clearance_at_lug_mm=round(drop,3),captured_areas_mm2=locks,
                maximum_radial_detent_travel_mm=round(travel,3),
                cell_to_flexed_tabs_min_mm=round(min_cell,3),
                clip_to_rotating_features_min_mm=round(min_clip,3),
                detent_travel_per_0_2_deg_mm=np.round(history,4).tolist())


if __name__=='__main__':
    data={}
    for label,path in [('smooth',OUT),('FDM',OUT/'FDM')]:
        result=audit(path)
        data[label]=result
        print(label,{k:v for k,v in result.items() if not k.startswith('detent_travel')},flush=True)
    (OUT/'lock_report.json').write_text(json.dumps(data,indent=2)+'\n',encoding='utf8')
