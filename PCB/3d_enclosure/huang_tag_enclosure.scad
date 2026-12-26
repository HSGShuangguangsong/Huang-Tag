// ============================================================================
// Huang-Tag v1.0 Parametric 3D-Printable Enclosure (OpenSCAD Source)
// Synchronized 1:1 with cad/dimensions.json and hardware/board_outline.dxf
//
// Features:
//   - Compact 33.2 x 33.2 x 8.4 mm pebble rounded-square form factor
//   - Support-free FDM printing (0.4 mm nozzle, 0.2 mm layer height)
//   - Asymmetric PCB anti-rotation / anti-flip keying ribs
//   - Tool-less snap-fit lip + fingernail pry notch for CR2032 replacement
//   - Mathematically tuned 4.06 kHz Helmholtz resonant chamber + Ø1.8 mm port
//   - Optional keychain lanyard loop (set add_lanyard_loop = true)
// ============================================================================

$fn = 64;

// Choose what to render: "assembled", "print_plate", "bottom", "top", "pcb_dummy"
part_view = "print_plate";

// Toggle optional corner lanyard loop (defaults to false for smallest size)
add_lanyard_loop = false;

// Core synchronized parameters (matches cad/dimensions.json)
outer_xy        = 33.2;
outer_r         = 9.5;
wall_t          = 1.8;
floor_t         = 0.8;
ceiling_t       = 0.8;
total_h         = 9.0;
split_z         = 5.6;
lip_top_z       = 6.6;
lip_t           = 0.82;
snap_clr        = 0.16;

// PCB parameters
pcb_xy          = 29.0;
pcb_r           = 7.4;
pcb_t           = 0.8;
pcb_z_bot       = 5.2;
pcb_z_top       = 6.0;
ledge_w         = 0.9;

// Asymmetric keying ribs (blocks 90/180 deg rotation AND upside-down flip)
key_left_y      =  3.5;
key_right_y     = -0.5;
key_rib_r       =  0.95;
key_notch_r     =  1.25;

// CR2032 battery clearance
bat_cx          =  0.0;
bat_cy          = -3.2;
bat_d           = 20.0;

// Helmholtz resonant chamber + Ø15 mm piezo disc
piezo_cx        =  0.0;
piezo_cy        = -5.5;
piezo_pocket_d  = 15.4;
piezo_ring_od   = 17.0;
chamber_d       = 13.4;
sound_port_d    =  1.8;
z_rim_bot       =  6.2;
z_piezo_top     =  6.8;
z_chamber_top   =  8.2;

inner_xy        = outer_xy - 2 * wall_t;
inner_r         = outer_r - wall_t;
lip_outer_xy    = inner_xy + 2 * lip_t;
lip_outer_r     = inner_r + lip_t;
skirt_in_xy     = lip_outer_xy + 2 * snap_clr;
skirt_in_r      = lip_outer_r + snap_clr;

module rsquare_2d(sz, r) {
    offset(r = r) square([sz - 2 * r, sz - 2 * r], center = true);
}

module lanyard_ear_2d() {
    if (add_lanyard_loop) {
        difference() {
            translate([0, outer_xy / 2 + 2.6]) circle(d = 9.0);
            translate([0, outer_xy / 2 + 2.8]) circle(d = 4.4);
        }
    }
}

module bottom_shell() {
    difference() {
        union() {
            // Stepped chamfered base
            linear_extrude(0.2) rsquare_2d(outer_xy - 1.2, outer_r - 0.6);
            translate([0, 0, 0.2]) linear_extrude(0.2) rsquare_2d(outer_xy - 0.8, outer_r - 0.4);
            translate([0, 0, 0.4]) linear_extrude(0.2) rsquare_2d(outer_xy - 0.4, outer_r - 0.2);
            translate([0, 0, 0.6]) linear_extrude(split_z - 0.6) union() { rsquare_2d(outer_xy, outer_r); lanyard_ear_2d(); }
            // Interlocking inner snap lip
            translate([0, 0, split_z]) linear_extrude(lip_top_z - split_z) rsquare_2d(lip_outer_xy, lip_outer_r);
        }
        // Main inner cavity above PCB ledge
        translate([0, 0, pcb_z_bot]) linear_extrude(lip_top_z - pcb_z_bot + 1) rsquare_2d(inner_xy, inner_r);
        // Battery & lower cavity below PCB ledge
        translate([0, 0, floor_t]) linear_extrude(pcb_z_bot - floor_t + 0.05) {
            intersection() {
                rsquare_2d(inner_xy, inner_r);
                union() {
                    rsquare_2d(inner_xy - 2 * ledge_w, inner_r - ledge_w);
                    translate([bat_cx, bat_cy]) circle(d = bat_d + 1.6);
                    translate([bat_cx, bat_cy]) square([26.6, 6.4], center = true);
                }
            }
        }
        // Fingernail pry notch on -Y edge (0.45mm outer recess)
        translate([-2.3, -outer_xy / 2 - 0.2, pcb_z_bot])
            cube([4.6, 0.65, split_z - pcb_z_bot + 0.2]);
    }
    // Asymmetric PCB keying ribs
    intersection() {
        translate([0, 0, floor_t]) linear_extrude(pcb_z_top - floor_t) rsquare_2d(lip_outer_xy, lip_outer_r);
        union() {
            translate([-14.65, key_left_y, floor_t]) cylinder(h = pcb_z_top - floor_t, r = key_rib_r);
            translate([ 14.65, key_right_y, floor_t]) cylinder(h = pcb_z_top - floor_t, r = key_rib_r);
        }
    }
}

module top_shell_upright() {
    difference() {
        union() {
            // Outer body
            translate([0, 0, split_z]) linear_extrude(total_h - 0.6 - split_z) union() { rsquare_2d(outer_xy, outer_r); lanyard_ear_2d(); }
            // Top chamfer
            translate([0, 0, total_h - 0.6]) linear_extrude(0.2) rsquare_2d(outer_xy - 0.4, outer_r - 0.2);
            translate([0, 0, total_h - 0.4]) linear_extrude(0.2) rsquare_2d(outer_xy - 0.8, outer_r - 0.4);
            translate([0, 0, total_h - 0.2]) linear_extrude(0.2) rsquare_2d(outer_xy - 1.2, outer_r - 0.6);
        }
        // Outer skirt cutout mating with bottom lip
        translate([0, 0, split_z - 0.1]) linear_extrude(lip_top_z - split_z + 0.15) rsquare_2d(skirt_in_xy, skirt_in_r);
        // Upper electronics headroom cavity
        translate([0, 0, lip_top_z]) linear_extrude(z_chamber_top - lip_top_z) rsquare_2d(inner_xy, inner_r);
        // Central Ø1.8 mm Helmholtz sound port
        translate([piezo_cx, piezo_cy, z_chamber_top - 0.1]) cylinder(h = ceiling_t + 0.5, d = sound_port_d);
        // Matching pry notch on -Y skirt (0.45mm outer recess)
        translate([-2.3, -outer_xy / 2 - 0.2, split_z - 0.1]) cube([4.6, 0.65, 0.5]);
    }
    // Piezo acoustic chamber & retaining rim
    difference() {
        translate([piezo_cx, piezo_cy, z_rim_bot]) cylinder(h = z_chamber_top - z_rim_bot, d = piezo_ring_od);
        translate([piezo_cx, piezo_cy, z_rim_bot - 0.1]) cylinder(h = z_piezo_top - z_rim_bot + 0.15, d = piezo_pocket_d);
        translate([piezo_cx, piezo_cy, z_piezo_top - 0.05]) cylinder(h = z_chamber_top - z_piezo_top + 0.2, d = chamber_d);
        // Wire pass-through slot in piezo rim
        translate([piezo_cx, piezo_cy, z_rim_bot - 0.1]) rotate([0, 0, 35])
            translate([piezo_pocket_d / 2, 0, 0]) cube([3.0, 2.6, z_piezo_top - z_rim_bot + 0.2], center = false);
    }
}

module pcb_dummy() {
    linear_extrude(pcb_t) difference() {
        rsquare_2d(pcb_xy, pcb_r);
        translate([-pcb_xy / 2, key_left_y]) circle(r = key_notch_r);
        translate([ pcb_xy / 2, key_right_y]) circle(r = key_notch_r);
    }
}

if (part_view == "print_plate") {
    translate([-20, 0, 0]) bottom_shell();
    translate([ 20, 0, total_h]) rotate([180, 0, 0]) top_shell_upright();
} else if (part_view == "assembled") {
    color("SlateGray") bottom_shell();
    color("MediumSeaGreen") translate([0, 0, pcb_z_bot]) pcb_dummy();
    color("DodgerBlue", 0.65) top_shell_upright();
} else if (part_view == "bottom") {
    bottom_shell();
} else if (part_view == "top") {
    translate([0, 0, total_h]) rotate([180, 0, 0]) top_shell_upright();
} else if (part_view == "pcb_dummy") {
    pcb_dummy();
}
