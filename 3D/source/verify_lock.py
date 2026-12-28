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
from shell_model import TURN, CORNERS, point_at, require
from generate_cad_and_pcb_sync import mesh_section

OUT = Path(__file__).resolve().parents[1] / 'output'


def audit(folder):
    def front(z):
        return mesh_section(folder/'huang_tag_top_shell.stl',2,z,9.)
    def back(z):
        return mesh_section(folder/'huang_tag_bottom_shell.stl',2,z)
    coin = Point(0,-3.2).buffer(10.0,quad_segs=256)
    # Include solder wings and the wider body envelope.
    clip = box(-13.10,-6.10,13.10,-.30).union(box(-10.6,-7.8,10.6,1.4))
    # Profiles at the two critical changes in the fixed receiver. The lower
    # through opening is the narrowest path during axial insertion.
    lip,channel = front(3.68),front(4.36)
    levels = [2.94,3.38,3.67,3.79,3.81,3.89,3.91,4.06,4.22,4.40,4.55,4.69,4.84,4.93,5.04,5.10]
    slices=[(z,back(z),front(z)) for z in levels]
    tips=[box(-1.6,13.3,1.6,15.3),box(-1.6,-15.3,1.6,-13.3)]
    tip_region=unary_union(tips)
    def turn(g,degree):
        return rotate(g,degree,origin=(0,0))
    # A single translation in Z must clear all of the insertion aperture.
    through=unary_union([front(z) for z in (3.01,3.41,3.71)])
    male=unary_union([m for z,m,h in slices])
    require(turn(male,-TURN).disjoint(through),'Obstructed at insertion')
    for wrong in [90,180,270]:
        require(turn(back(4.4).difference(tip_region),-TURN+wrong).intersects(lip),
                'Asymmetric lug failed to key orientation')
    drop=turn(back(4.4),-TURN).distance(through)
    # Reverse rotation is necessary for opening. Check all four corners after a
    # small axial pull. A positive area for each is a mechanical stop.
    locks=[]
    for a,_ in CORNERS:
        corner=Point(*point_at(18.05,a+TURN/2)).buffer(2.1)
        area=lip.intersection(back(3.98)).intersection(corner).area
        require(area>.54,'Missing retaining lip')
        locks.append(round(area,3))
    require(turn(back(4.37),.7).difference(turn(tip_region,.7)).intersects(channel),
            'Forward end stop missing')
    require(turn(back(4.37),-TURN-1.1).difference(turn(tip_region,-TURN-1.1)).intersects(lip),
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
    moving=back(4.4)
    worst=unary_union([moving.difference(tip_region)]+[
        translate(moving.intersection(p),yoff=-s*travel) for p,s in zip(tips,(1,-1))])
    for a in samples:
        m=turn(worst,a)
        min_cell=min(min_cell,m.distance(coin))
        min_clip=min(min_clip,m.distance(clip))
    require(min_cell>.20 and min_clip>.22,'Battery clearance')
    require(through.disjoint(coin) and through.disjoint(clip),'Static wall vs battery clip')
    require(back(2.45).difference(tip_region).disjoint(Point(0,0).buffer(14.55,quad_segs=96)),'Battery cavity')
    return dict(turn_samples=len(samples),z_sections=len(levels),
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
