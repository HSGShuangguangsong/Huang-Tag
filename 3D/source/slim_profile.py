"""Single dimensional source for the board, shell, renderer and validation."""
from copy import deepcopy
import json
from pathlib import Path


def profile(source=None):
    return deepcopy(source) if source is not None else json.loads(
        Path(__file__).with_name("dimensions.json").read_bytes())


D = profile()
E = D["enclosure"]
LOCK = E["lock"]
SIDE, CORNER, SPLIT = E["outer_size_xy"], E["outer_corner_radius"], E["split_z"]
MARK, FLOOR, ROOF = E["engraving_depth"], E["bottom_floor_thickness"], E["top_ceiling_thickness"]
PORT, CHAMBER = (D["acoustics_piezo"][k] for k in ("sound_port_diameter","chamber_height"))
BASELINE = D["previous_shell_mm3"]["8.3"]


def cavity(e,p):
    return (p['size_xy'] + 2*e['pcb_clearance_xy'],
            p['corner_radius'] + e['pcb_clearance_xy'])


def export_scad_parameters(path,d):
    """Refresh the embedded OpenSCAD dimensions so the .scad still works by itself."""
    e,p,b,a=(d[k] for k in ('enclosure','pcb','battery_cr2032','acoustics_piezo'))
    lock=e['lock']
    left,right=p['keying_notches']
    params=dict(outer_xy=e['outer_size_xy'],outer_r=e['outer_corner_radius'],
                lid_roll=e['roll_front'],base_roll=e['roll_rear'],seam=e['seam_radius'],
                wall_t=e['wall_thickness'],floor_t=e['bottom_floor_thickness'],
                total_h=e['total_height'],split_z=e['split_z'],turn=lock['turn_deg'],
                locks=lock['corners'],pcb_xy=p['size_xy'],pcb_r=p['corner_radius'],
                pcb_t=p['thickness'],pcb_z_bot=p['z_bottom'],pcb_z_top=p['z_top'],
                key_left_y=left['y'],key_right_y=right['y'],key_rib_r=left['shell_rib_radius'],
                key_notch_r=left['pcb_notch_radius'],bat_cx=b['center_x'],bat_cy=b['center_y'],
                bat_d=b['diameter'],piezo_cx=a['center_x'],piezo_cy=a['center_y'],
                piezo_pocket_d=a['pocket_diameter'],piezo_ring_od=a['ring_outer_diameter'],
                chamber_d=a['chamber_diameter'],z_rim_bot=a['z_rim_bottom'],
                z_piezo_top=a['z_piezo_top'],z_chamber_top=a['z_chamber_top'],
                sound_port_d=a['sound_port_diameter'],port_y=a['port_center_y'],
                slot_angle=a['wire_slot_angle_deg'],slot_width=a['wire_slot_width'],
                rail_x=p['rail_x'],rail_y=p['rail_y'],rail_w=p['rail_width'],rail_l=p['rail_length'],
                rear_size=e['rear_cavity_size'],rear_r=e['rear_cavity_radius'],
                key_x=right['shell_rib_x'],mark_depth=e['engraving_depth'],flare=a['neck_flare'])
    params.update({k:v for k,v in lock.items() if k not in ('turn_deg','corners')})
    params['track_r']=params.pop('track')
    src=path.read_text('utf8')
    start=src.index('outer_xy = ')
    end=src.index('mark_y = ',start)
    lines=[f'{k} = {json.dumps(v)};' for k,v in params.items()]
    path.write_text(src[:start]+'\n'.join(lines)+'\n'+src[end:],'utf8')
