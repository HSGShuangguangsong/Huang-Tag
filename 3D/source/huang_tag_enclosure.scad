// Huang-Tag  |  rounded square enclosure for R1.2D  |  millimetres
// F6 exports the physical shell. The enamel tint in preview is a finish suggestion.
// PCB and piezo datums remain fixed in the front housing. The back turns by 10 degrees.
part_view = "assembled"; // [assembled,insert,exploded,print_plate,bottom,top,pcb_dummy]
fdm = false;             // true: tangent 45 degree start on the bed
add_lanyard_loop = false;
$fn = 256;

// Generated parameters from dimensions.json
outer_xy = 31.5;
outer_r = 6.2;
lid_roll = 1.6;
base_roll = 1.5;
seam = 0.085;
wall_t = 1.45;
floor_t = 0.6;
total_h = 7.7;
split_z = 2.5;
turn = 10.0;
locks = [[45.0, 4.9], [135.0, 3.05], [225.0, 3.05], [315.0, 3.05]];
pcb_xy = 28.0;
pcb_r = 7.2;
pcb_t = 0.6;
pcb_z_bot = 4.8;
pcb_z_top = 5.4;
key_left_y = 3.5;
key_right_y = -0.5;
key_rib_r = 0.6;
key_notch_r = 0.85;
bat_cx = 0.0;
bat_cy = -3.2;
bat_d = 20.0;
piezo_cx = 0.0;
piezo_cy = -5.5;
piezo_pocket_d = 15.4;
piezo_ring_od = 17.0;
chamber_d = 13.4;
z_rim_bot = 5.6;
z_piezo_top = 6.4;
z_chamber_top = 7.1;
sound_port_d = 1.0;
port_y = -8.001;
slot_angle = 35.0;
slot_width = 2.6;
rail_x = 13.65;
rail_y = -3.65;
rail_w = 1.0;
rail_l = 3.4;
rear_size = 29.3;
rear_r = 7.85;
key_x = 14.1;
mark_depth = 0.1;
flare = 0.18;
stem = 16.91;
bore = 17.16;
head = 17.75;
under = 3.3;
shelf = 3.23;
lug_top = 4.46;
ceiling = 4.66;
toe = 14.8;
support_z = 4.74;
rest_z = 5.46;
flex_tip = 14.71;
head_slope = [17.13, 17.55];
lip_slope = [17.36, 17.76];
mouth = 0.95;
stop = 0.32;
track_r = 17.96;
mark_y = outer_xy*.055;
mark_scale = outer_xy*.286/576;
mark_bevel = .075;
dot_y = outer_xy*.34;
dot_depth = mark_depth;
inner_xy = outer_xy-2*wall_t;
inner_r = pcb_r+(inner_xy-pcb_xy)/2;
eps = .025;

assert(abs(port_y-piezo_cy)+sound_port_d/2 < chamber_d/2);
assert(total_h-z_chamber_top-mark_depth > .499);
assert(total_h-split_z>lid_roll+seam && split_z>base_roll+seam);

module rsq(s,r) {
    offset(r=r) square([s-2*r,s-2*r],center=true);
}
module rounded_at(s,r,lo,hi) {
    translate([0,0,lo]) linear_extrude(hi-lo) rsq(s,r);
}

// Every outline is a CCW loop with matching vertices. Side quads are split into triangles.
module loft(loops) {
    n=len(loops[0]); m=len(loops);
    polyhedron(points=[for(r=loops) each r],
        faces=concat(
            [[for(i=[0:n-1]) i]],
            [for(j=[0:m-2],i=[0:n-1])
                let(a=j*n+i,b=j*n+(i+1)%n) each [[a,a+n,b+n],[a,b+n,b]]],
            [[for(i=[n-1:-1:0]) (m-1)*n+i]]),convexity=12);
}
function perimeter(d,z)=
    [for(q=[0:3],a=[0:1.25:90])
        let(t=q*90+a,u=outer_xy/2-outer_r,r=outer_r-d)
        [u*(q==0||q==3?1:-1)+r*cos(t),u*(q<2?1:-1)+r*sin(t),z]];
module skin(h,r) {
    start=fdm?45:0;
    loops=concat(
        fdm ? [perimeter(r*(2-sqrt(2)),0)] : [],
        [for(a=[start:1.25:90]) perimeter(r*(1-sin(a)),r*(1-cos(a)))],
        [for(a=[0:10:90]) perimeter(seam*(1-cos(a)),h-seam+seam*sin(a))]);
    loft(loops);
}
module lanyard() {
    if(add_lanyard_loop) translate([0,outer_xy/2+2.6,1])
        difference() { cylinder(h=3,d=9); translate([0,.2,-eps]) cylinder(h=3+2*eps,d=4.4); }
}
// Rear-view clockwise lock. One wider ear makes the insertion orientation unique.
module track(r0,r1,a,b,z0,z1) {
    rotate([0,0,a]) rotate_extrude(angle=b-a,$fn=900,convexity=6)
        translate([r0,z0]) square([r1-r0,z1-z0]);
}
module along_r(poly,from,to,rot=0) {
    rotate([0,0,rot]) translate([from,0,0]) rotate([90,0,90])
        linear_extrude(to-from) polygon(poly);
}
module lug(d,h) {
    a=d+turn/2-h; b=d+turn/2+h;
    track(toe+.10,head-.09,a-.18,b+.18,floor_t-.04,split_z);
    difference() {
        rotate([0,0,a]) rotate_extrude(angle=b-a,$fn=900,convexity=6)
            polygon([[toe,floor_t-.06],[stem,floor_t-.06],[stem,under],
                     [head_slope[0],under],[head_slope[1],under+head_slope[1]-head_slope[0]],[head,under+head_slope[1]-head_slope[0]],[head,lug_top-.16],
                     [head-.16,lug_top],[stem-.66,lug_top],[stem-.66,support_z],[toe,support_z]]);
        along_r([[-.60,under-.40],[.20,under-.40],[.20,under+.36],[-.60,under-.04]],stem-.26,19,b);
    }
}
module groove(d,h) {
    a=d-turn/2-h-mouth; b=d+turn/2+h+stop;
    m=d-turn/2+h+mouth;
    // Cut the cross-section in one sweep to avoid coincident faces.
    track(stem-1.01,track_r+.001,a,m,split_z-.10,ceiling+.001);
    rotate([0,0,a]) rotate_extrude(angle=b-a,$fn=900,convexity=6)
        polygon([[stem-1.01,split_z-.10],[bore,split_z-.10],[bore,shelf],
                 [lip_slope[0],shelf],[lip_slope[1],shelf+lip_slope[1]-lip_slope[0]],[track_r,shelf+lip_slope[1]-lip_slope[0]],[track_r,ceiling],[stem-1.01,ceiling]]);
}
module flexure() {
    // A single clipped profile avoids coplanar triangles on the detent tip.
    intersection(){
        along_r([[13.36,floor_t-.06],[14.68,floor_t-.06],
                 [14.42,floor_t+.20],[14.42,3.41],[14.90,3.89],
                 [14.90,4.06],[14.42,4.54],[14.42,4.56],[13.62,4.56],
                 [13.62,floor_t+.20]],-1.4,1.4);
        union() {
            translate([-1.5,13.1,0]) cube([3,2,1.2]);
            linear_extrude(4.8) polygon([[-1.6,13.1],[1.6,13.1],[1.6,14.42],[.710286,14.42],
                                         [.18,flex_tip],[-.18,flex_tip],[-.710286,14.42],[-1.6,14.42]]);
        }
    }
}
module receivers() {
    translate([-2.1,14.15,split_z-.1]) cube([6.5,.40,4.82-split_z]);
    for (pts=[[[-1.02,14.45],[-.30,14.88],[.30,14.88],[1.02,14.45]],
              [[1.66,14.43],[2.16,14.81],[3.12,14.81],[3.62,14.43]]])
        translate([0,0,split_z-.1]) linear_extrude(4.82-split_z) polygon(pts);
}
module bottom_shell() {
    difference() {
        union() {
            difference(){
                skin(split_z,base_roll);
                rounded_at(rear_size,rear_r,floor_t,split_z+eps);
            }
            for (k=locks) lug(k.x,k.y);
            for (ang=[0,180]) rotate([0,0,ang]) flexure();
        }
        translate([-.26,-15.92,1.38]) cube([.52,.50,.91]);
        for (side=[-1,1],p=[[10,2.4],[11.45,3.25],[12.9,2.4]])
            translate([side*p.x-.32,-p.y,-.1]) cube([.64,2*p.y,.20]);
        track(11.65,12.26,70,102,-.1,.10);
        translate([0,0,-.1]) linear_extrude(.20)
            polygon([[-2.12,12.78],[-4.53,11.15],[-1.75,10.70]]);
    }
}

// The app's 576-unit rounded H outline, with parallel-offset arcs for the bevel.
arcs=[[-216,-232,56,180,90],[-168,-232,56,270,90],[-64,-120,48,180,-90],
      [64,-120,48,90,-90],[168,-232,56,180,90],[216,-232,56,270,90],
      [216,232,56,0,90],[168,232,56,90,90],[64,120,48,0,-90],
      [-64,120,48,270,-90],[-168,232,56,0,90],[-216,232,56,90,90]];
function glyph(d,z)=[for(a=arcs,i=[0:16])
    let(t=a[3]+a[4]*i/16,r=a[2]*mark_scale+(a[4]>0?d:-d))
    [a[0]*mark_scale+r*cos(t),mark_y+a[1]*mark_scale+r*sin(t),z]];
module engraving() {
    loft([glyph(0,total_h-mark_depth),glyph(0,total_h-mark_bevel),
          glyph(mark_bevel+eps,total_h+eps)]);
    translate([0,dot_y,total_h-dot_depth]) cylinder(h=dot_depth+eps,
        r1=outer_xy*.013-dot_depth,r2=outer_xy*.013+eps);
}
module cover_rim() {
    translate([piezo_cx,piezo_cy,0]) difference() {
        translate([0,0,z_rim_bot]) cylinder(h=z_chamber_top-z_rim_bot+eps,d=piezo_ring_od);
        translate([0,0,z_rim_bot-eps]) cylinder(h=z_piezo_top-z_rim_bot+eps,d=piezo_pocket_d);
        translate([0,0,z_piezo_top-eps]) cylinder(h=z_chamber_top-z_piezo_top+3*eps,d=chamber_d);
        // Slot centred on the 35 degree wire path.
        rotate([0,0,slot_angle]) translate([piezo_pocket_d/2-1.5,-slot_width/2,z_rim_bot-eps])
            cube([3,slot_width,z_piezo_top-z_rim_bot+eps]);
    }
}
module top_shell_upright() {
    difference() {
        translate([0,0,total_h]) rotate([180,0,0]) skin(total_h-split_z,lid_roll);
        rounded_at(inner_xy,inner_r,split_z-eps,z_chamber_top);
        for(k=locks) groove(k.x,k.y);
        for (ang=[0,180]) rotate([0,0,ang]) receivers();
        along_r([[-3.35,3.55],[-2.73,2.74],[-2.11,3.55]],15.43,17,-90);
        translate([-.26,-15.92,2.72]) cube([.52,.50,.97]);
        translate([0,port_y,z_chamber_top-eps])
            cylinder(d=sound_port_d,h=total_h-z_chamber_top+2*eps);
        translate([0,port_y,total_h-flare])
            cylinder(r1=sound_port_d/2,r2=sound_port_d/2+flare+eps,h=flare+eps);
        engraving();
    }
    for(k=locks) track(toe+.22,bore+.29,k.x-3,k.x+7,rest_z,z_chamber_top+.08);
    for(side=[-1,1]) translate([side*rail_x-rail_w/2,rail_y-rail_l/2,rest_z]) cube([rail_w,rail_l,z_chamber_top+.06-rest_z]);
    for(k=[[-key_x,key_left_y],[key_x,key_right_y]])
        translate([k.x,k.y,3.06]) cylinder(r=key_rib_r,h=z_chamber_top+.08-3.06);
    cover_rim();
}
module face_down() {
    translate([0,0,total_h]) rotate([180,0,0]) top_shell_upright();
}
module pcb_dummy() {
    linear_extrude(pcb_t) difference() {
        rsq(pcb_xy,pcb_r);
        for(k=[[-pcb_xy/2,key_left_y],[pcb_xy/2,key_right_y]]) translate(k) circle(r=key_notch_r);
    }
}
module cover_preview() {
    color("#d6dfea") top_shell_upright();
    if($preview) color("#506888") translate([0,0,total_h-mark_depth])
        linear_extrude(.007) polygon([for(p=glyph(0,0)) [p.x,p.y]]);
}
if(part_view=="assembled" || part_view=="exploded" || part_view=="insert") {
    gap=part_view=="exploded"?8:0;
    // Separate the display meshes by 10 microns so exported previews have no coincident faces.
    color("#a6b4c7") translate([0,0,-gap-.01])
        rotate([0,0,part_view=="assembled"?0:-turn]) bottom_shell();
    if(gap>0) color("#21495b") translate([0,0,pcb_z_bot]) pcb_dummy();
    translate([0,0,gap]) cover_preview();
} else if(part_view=="print_plate") {
    translate([-19,0,0]) bottom_shell();
    translate([19,0,0]) face_down();
} else if(part_view=="bottom") bottom_shell();
else if(part_view=="top") face_down();
else if(part_view=="pcb_dummy") pcb_dummy();
