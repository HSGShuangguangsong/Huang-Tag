#!/usr/bin/env python3
"""Huang-Tag mechanical build, PCB/part checks and true mesh section views.

Read the existing mechanical datums from dimensions.json. Only --export-dxf
writes outside the 3D directory. See shell_model.py for the skin.
"""

from __future__ import annotations

import json
import math
import argparse
from slim_profile import profile, cavity
from shell_model import CORNER, CORNERS, TURN, TOE, HEAD, export_shells, indexed_mesh, pcb_shape, write_stl
from pathlib import Path
from typing import Dict, List

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import Circle, Polygon as MplPolygon, Rectangle
import numpy as np
from shapely.geometry import MultiPolygon, Polygon, box
from shapely.ops import unary_union

SCRIPT_DIR = Path(__file__).resolve().parent
DIM_PATH = SCRIPT_DIR / "dimensions.json"
OUT_CAD = SCRIPT_DIR.parent / "output"
OUT_HW = SCRIPT_DIR.parents[1] / "PCB" / "kicad"


# ---------------------------------------------------------------------------
# 2D Primitives
# ---------------------------------------------------------------------------

def rounded_square(size_xy: float, radius: float, segs_per_quarter: int = 16) -> Polygon:
    """Create a centered rounded square polygon with exact arc vertices."""
    half = size_xy / 2.0
    r = min(radius, half - 1e-4)
    inner = half - r
    pts: List[tuple[float, float]] = []
    corners = [
        (inner, inner, 0.0, math.pi / 2.0),
        (-inner, inner, math.pi / 2.0, math.pi),
        (-inner, -inner, math.pi, 1.5 * math.pi),
        (inner, -inner, 1.5 * math.pi, 2.0 * math.pi),
    ]
    for cx, cy, a0, a1 in corners:
        for i in range(segs_per_quarter + 1):
            a = a0 + (a1 - a0) * (i / segs_per_quarter)
            pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return Polygon(pts)


def circle_poly(cx: float, cy: float, radius: float, segs: int = 48) -> Polygon:
    angles = np.linspace(0.0, 2.0 * math.pi, segs, endpoint=False)
    pts = [(cx + radius * math.cos(a), cy + radius * math.sin(a)) for a in angles]
    return Polygon(pts)


def rect_poly(cx: float, cy: float, w: float, h: float, angle_deg: float = 0.0) -> Polygon:
    hw, hh = w / 2.0, h / 2.0
    raw = [(-hw, -hh), (hw, -hh), (hw, hh), (-hw, hh)]
    rad = math.radians(angle_deg)
    ca, sa = math.cos(rad), math.sin(rad)
    pts = [(cx + x * ca - y * sa, cy + x * sa + y * ca) for x, y in raw]
    return Polygon(pts)


# ---------------------------------------------------------------------------
# Section views through the actual assembled STL meshes
# ---------------------------------------------------------------------------

def mesh_section(outer, axis, slice_at, flip_z=None):
    """Closed polygons cut through actual binary STL triangles, in assembly coordinates."""
    from shapely.ops import linemerge
    records = np.fromfile(outer, dtype=[("n","<3f4"),("v","<f4",(3,3)),("attr","<u2")], offset=84)
    vs=records["v"].astype(float)
    if flip_z is not None:
        vs[:,:,1] *= -1
        vs[:,:,2] = flip_z - vs[:,:,2]
    # Offset avoids hits on exact vertices and seams of the analytic cylinders.
    cut = slice_at + .000137
    hits=(vs[:,:,axis].min(axis=1)<cut) & (vs[:,:,axis].max(axis=1)>cut)
    lines=[]
    u,v=[k for k in range(3) if k!=axis]
    for tri in vs[hits]:
        crossing=[]
        for j in range(3):
            a,b=tri[j-1],tri[j]
            if (a[axis]<cut)!=(b[axis]<cut):
                q=a+(b-a)*((cut-a[axis])/(b[axis]-a[axis]))
                crossing.append((round(q[u],7),round(q[v],7)))
        if len(crossing)==2 and crossing[0]!=crossing[1]:
            lines.append(crossing)
    path=linemerge(lines)
    result=Polygon()
    for ring in path.geoms if hasattr(path,'geoms') else [path]:
        if not ring.is_ring:
            raise ValueError(f"Open section through {outer} on axis {axis}")
        result=result.symmetric_difference(Polygon(ring))
    return result


def export_polygon_to_dxf(poly: Polygon, dxf_path: Path) -> None:
    coords = list(poly.exterior.coords)
    lines = [
        "0", "SECTION",
        "2", "HEADER",
        "9", "$INSUNITS",
        "70", "4",  # millimeters
        "0", "ENDSEC",
        "0", "SECTION",
        "2", "ENTITIES",
    ]
    for i in range(len(coords) - 1):
        x1, y1 = coords[i]
        x2, y2 = coords[i + 1]
        lines += [
            "0", "LINE",
            "8", "Edge.Cuts",
            "10", f"{x1:.6f}",
            "20", f"{y1:.6f}",
            "30", "0.0",
            "11", f"{x2:.6f}",
            "21", f"{y2:.6f}",
            "31", "0.0",
        ]
    lines += ["0", "ENDSEC", "0", "EOF"]
    dxf_path.parent.mkdir(parents=True, exist_ok=True)
    dxf_path.write_text("\n".join(lines) + "\n", encoding="ascii")


# ---------------------------------------------------------------------------
# Main Design Geometry Assembly + Collision & Acoustic Verifier
# ---------------------------------------------------------------------------

def build_pcb_polygon(dim: dict) -> Polygon:
    pcb = dim["pcb"]
    base = rounded_square(pcb["size_xy"], pcb["corner_radius"], segs_per_quarter=16)
    for kn in pcb["keying_notches"]:
        notch = circle_poly(kn["x"], kn["y"], kn["pcb_notch_radius"], segs=24)
        base = base.difference(notch)
    return base


def main() -> None:
    parser=argparse.ArgumentParser()
    parser.add_argument('--export-dxf',action='store_true',help='Also rebuild the board outline in the KiCad folder')
    args=parser.parse_args()
    dim = profile(json.loads(DIM_PATH.read_text(encoding="utf-8")))
    enc = dim["enclosure"]
    pcb = dim["pcb"]
    bat = dim["battery_cr2032"]
    aco = dim["acoustics_piezo"]

    outer_xy = enc["outer_size_xy"]
    outer_r = CORNER
    wall = enc["wall_thickness"]
    inner_xy, inner_r = cavity(enc,pcb)

    outer_full = rounded_square(outer_xy, outer_r, segs_per_quarter=16)
    inner_cav = rounded_square(inner_xy, inner_r, segs_per_quarter=16)
    pcb_poly = build_pcb_polygon(dim)

    # Keying ribs attached to bottom shell inner wall
    key_ribs = unary_union([
        circle_poly(kn["shell_rib_x"], kn["y"], kn["shell_rib_radius"], segs=24)
        for kn in pcb["keying_notches"]
    ]).intersection(outer_full)

    # Project the four rotating posts onto the tray at the locked angle.
    def post_polygon(diag,half):
        ang = np.radians(np.linspace(diag+TURN/2-half,diag+TURN/2+half,20))
        return Polygon([(r*math.cos(t),r*math.sin(t)) for r,angles in
                        [(TOE,ang),(HEAD,ang[::-1])] for t in angles])
    posts=[post_polygon(diag,half) for diag,half in CORNERS]
    px, py = aco["center_x"], aco["center_y"]
    ring_outer = circle_poly(px, py, aco["ring_outer_diameter"] / 2., segs=96)
    results = export_shells(dim,OUT_CAD)
    stats_bot,stats_top=(results["smooth"][n] for n in ("bottom","top"))
    port_y=results["smooth"]["port_center_mm"][1]
    verts,faces=indexed_mesh(pcb_shape(pcb))
    verts[:,2]-=pcb["z_bottom"]
    stats_pcb=write_stl(OUT_CAD / "huang_tag_pcb_dummy.stl",(verts,faces))
    if args.export_dxf:
        from slim_profile import export_scad_parameters
        export_scad_parameters(SCRIPT_DIR/"huang_tag_enclosure.scad",dim)
        export_polygon_to_dxf(pcb_poly, OUT_HW / "board_outline.dxf")

    # ------------------------------------------------------------------
    # 2. Automated Engineering Assertions (Collisions, Clearances, Acoustics)
    # ------------------------------------------------------------------
    errors: List[str] = []

    # Check STL manifold integrity
    for name, st in [("bottom_shell", stats_bot), ("top_shell", stats_top), ("pcb_dummy", stats_pcb)]:
        if st["naked_edges"] != 0 or st["non_manifold_edges"] != 0 or st["volume_mm3"] <= 0:
            errors.append(f"Mesh error in {name}: {st}")

    # Check PCB fits strictly inside front cavity AND does NOT collide with keying ribs
    pcb_in_cav = inner_cav.difference(key_ribs)
    if not pcb_in_cav.contains(pcb_poly):
        overlap = pcb_poly.difference(pcb_in_cav).area
        errors.append(f"PCB collides with inner wall or keying ribs! overlap={overlap:.4f} mm^2")

    # Check all seven incorrect board orientations.
    from shapely.affinity import rotate, scale
    pcb_rot180 = rotate(pcb_poly, 180, origin=(0, 0))
    pcb_flipx = scale(pcb_poly, xfact=-1, yfact=1, origin=(0, 0))
    for reflected, poly in ((False, pcb_poly),(True, pcb_flipx)):
        for angle in (0,90,180,270):
            if not reflected and angle==0:
                continue
            if pcb_in_cav.contains(rotate(poly, angle, origin=(0,0))):
                errors.append(f"Keying failure: angle={angle}, reflected={reflected}")

    # Check top-side components fit inside PCB, don't collide with piezo outer ring, and clear ceiling
    ant_box = box(
        pcb["antenna_keepout"]["x_min"],
        pcb["antenna_keepout"]["y_min"],
        pcb["antenna_keepout"]["x_max"],
        pcb["antenna_keepout"]["y_max"],
    )
    comp_polys: Dict[str, Polygon] = {}
    for cname, c in dim["components_top"].items():
        cp = rect_poly(c["x"], c["y"], c["w"], c["h"], c["rotation_deg"])
        comp_polys[cname] = cp
        if not pcb_poly.contains(cp):
            errors.append(f"Component {cname} protrudes outside PCB outline!")
        if cp.intersects(ring_outer):
            errors.append(f"Component {cname} collides with Top Shell piezo acoustic ring (overlap={cp.intersection(ring_outer).area:.3f} mm^2)!")
        if cp.intersects(ant_box):
            errors.append(f"Component {cname} intrudes into 2.4GHz antenna keepout zone!")
        top_z = pcb["z_top"] + c["z_height"] + pcb["top_solder_allowance"]
        if top_z > aco["z_chamber_top"] - 0.25 + 1e-8:
            errors.append(f"Component {cname} Z top ({top_z:.2f} mm) too close to ceiling ({aco['z_chamber_top']:.2f} mm)!")

    # Check pairwise component collisions
    cnames = list(comp_polys.keys())
    for i in range(len(cnames)):
        for j in range(i + 1, len(cnames)):
            if comp_polys[cnames[i]].intersects(comp_polys[cnames[j]]):
                errors.append(f"Component collision: {cnames[i]} <-> {cnames[j]}")

    # Check CR2032 does NOT overlap antenna keepout zone!
    bat_circle = circle_poly(bat["center_x"], bat["center_y"], bat["diameter"] / 2.0, segs=64)
    if bat_circle.intersects(ant_box):
        errors.append("RF CRITICAL: CR2032 metal coin cell overlaps 2.4GHz antenna keepout zone!")
    bat_to_ant_gap = pcb["antenna_keepout"]["y_min"] - (bat["center_y"] + bat["diameter"] / 2.0)

    # Check Bottom ISP Test Pads stay strictly inside PCB and completely outside Antenna Keepout & CR2032!
    for tp in dim["isp_test_pads_bottom"]:
        tp_c = circle_poly(tp["x"], tp["y"], tp["d"] / 2.0 + 0.2, segs=24)
        if not pcb_poly.contains(tp_c):
            errors.append(f"Bottom test pad {tp['name']} is too close to PCB edge/notch!")
        if tp_c.intersects(ant_box):
            errors.append(f"RF CRITICAL: Bottom test pad {tp['name']} intrudes into 2.4GHz antenna keepout!")
        if tp_c.intersects(bat_circle):
            errors.append(f"Bottom test pad {tp['name']} overlaps CR2032 battery!")

    # Helmholtz Acoustic Resonance Calculation
    c_sound = aco["speed_of_sound_m_s"]
    v_ch = math.pi * ((aco["chamber_diameter"] / 2.0) ** 2) * aco["chamber_height"] * 1e-9  # m^3
    a_port = math.pi * ((aco["sound_port_diameter"] / 2.0) ** 2) * 1e-6  # m^2
    l_eff = (enc["top_ceiling_thickness"] + aco["neck_end_correction"] * aco["sound_port_diameter"]) * 1e-3  # m
    f_helmholtz = (c_sound / (2.0 * math.pi)) * math.sqrt(a_port / (v_ch * l_eff))

    if not aco["frequency_range_Hz"][0] <= f_helmholtz <= aco["frequency_range_Hz"][1]:
        raise ValueError('Acoustic design out of range')
    for result in results.values():
        result['acoustics'] = dict(air_volume_mm3=round(v_ch*1e9,5), neck_effective_mm=round(l_eff*1000,4),
                                   speed_of_sound_m_s=c_sound, estimate_Hz=round(f_helmholtz,4))
    (OUT_CAD/'fit_report.json').write_text(json.dumps(results,indent=2)+'\n',encoding='utf8')
    print("=== HUANG-TAG CAD & PCB SYNC REPORT ===")
    print(f"Outer Enclosure  : {outer_xy:.1f} x {outer_xy:.1f} x {enc['total_height']:.1f} mm (R={outer_r:.2f} mm)")
    print(f"PCB Outline      : {pcb['size_xy']:.1f} x {pcb['size_xy']:.1f} x {pcb['thickness']:.1f} mm (R={pcb['corner_radius']:.1f} mm)")
    print(f"Bottom Shell STL : {stats_bot}")
    print(f"Top Shell STL    : {stats_top} (exterior face down, FDM option in output/FDM)")
    print(f"PCB Dummy STL    : {stats_pcb}")
    print(f"Battery->Antenna : {bat_to_ant_gap:.2f} mm clear metal-free gap")
    print(f"Helmholtz Cavity : D={aco['chamber_diameter']}mm, H={aco['chamber_height']}mm, Port=Ø{aco['sound_port_diameter']}mm -> f_H = {f_helmholtz:.0f} Hz (target 4000 Hz)")
    print(f"Bayonet          : {len(CORNERS)} lugs, {TURN:g} degrees clockwise from rear")
    print(f"Keying Proof     : 180-deg blocked={not pcb_in_cav.contains(pcb_rot180)}, Flip-X blocked={not pcb_in_cav.contains(pcb_flipx)}")

    # ------------------------------------------------------------------
    # 3. Render Multi-View Verification Blueprint (assembly_preview.png)
    # ------------------------------------------------------------------
    fig = plt.figure(figsize=(15, 10), dpi=160, facecolor="#0f1419")
    fig.suptitle(
        f"Huang-Tag    /    Housing fit    /    R1.2D PCB  |  "
        f"{outer_xy:.1f} x {outer_xy:.1f} x {enc['total_height']:.1f} mm  |  "
        f"Nominal acoustic estimate {f_helmholtz:.0f} Hz  |  Errors = {len(errors)}",
        color="#f0f4f8",
        fontsize=13,
        fontweight="bold",
        y=0.97,
    )

    def draw_poly(ax, poly_or_mp, fc, ec, lw=1.2, alpha=1.0, zorder=2, label=None):
        polys = list(poly_or_mp.geoms) if isinstance(poly_or_mp, MultiPolygon) else [poly_or_mp]
        for idx, p in enumerate(polys):
            patch = MplPolygon(
                list(p.exterior.coords),
                closed=True,
                facecolor=fc,
                edgecolor=ec,
                linewidth=lw,
                alpha=alpha,
                zorder=zorder,
                label=label if idx == 0 else None,
            )
            ax.add_patch(patch)
            for hole in p.interiors:
                hp = MplPolygon(
                    list(hole.coords),
                    closed=True,
                    facecolor="#182028",
                    edgecolor=ec,
                    linewidth=lw * 0.8,
                    alpha=1.0,
                    zorder=zorder + 0.1,
                )
                ax.add_patch(hp)

    # Panel 1: Top-Down PCB + Enclosure Overlay (F.Cu + Piezo Shadow + Antenna Keepout)
    ax1 = fig.add_subplot(2, 2, 1, facecolor="#182028")
    ax1.set_title("1. Top-Down Assembly (Shell + Keyed PCB + F.Cu + Piezo Ring)", color="#e2e8f0", fontsize=10.5)
    draw_poly(ax1, outer_full, "#2c3845", "#94a3b8", lw=1.4, zorder=1)
    draw_poly(ax1, inner_cav, "#182028", "#64748b", lw=0.9, zorder=2)
    draw_poly(ax1, key_ribs, "#f59e0b", "#fbbf24", lw=1.0, zorder=6, label="Locators")
    draw_poly(ax1, pcb_poly, "#0f5132", "#34d399", lw=1.3, alpha=0.9, zorder=3, label="PCB")
    # Antenna keepout
    ax1.add_patch(
        Rectangle(
            (pcb["antenna_keepout"]["x_min"], pcb["antenna_keepout"]["y_min"]),
            pcb["antenna_keepout"]["x_max"] - pcb["antenna_keepout"]["x_min"],
            pcb["antenna_keepout"]["y_max"] - pcb["antenna_keepout"]["y_min"],
            facecolor="#ef4444",
            edgecolor="#fca5a5",
            linestyle="--",
            alpha=0.22,
            lw=1.2,
            zorder=4,
            label="2.4GHz Antenna Keepout",
        )
    )
    # Draw PCB IFA antenna trace
    ant_pts = [
        (3.39, 7.38), (3.39, 12.35), (-9.8, 12.35), (-9.8, 10.05), (-7.1, 10.05),
    ]
    ax1.plot([p[0] for p in ant_pts], [p[1] for p in ant_pts], color="#fbbf24", lw=2.4, zorder=7)
    ax1.plot([6.52, 6.52, 3.39], [6.89, 12.35, 12.35], color="#fbbf24", lw=2.0, zorder=7)
    # CR2032 dashed outline (on bottom side)
    ax1.add_patch(
        Circle(
            (bat["center_x"], bat["center_y"]),
            bat["diameter"] / 2.0,
            fill=False,
            edgecolor="#38bdf8",
            linestyle=":",
            lw=1.5,
            zorder=5,
            label="CR2032 (Bottom Side)",
        )
    )
    # Piezo outer ring & sound port
    ax1.add_patch(
        Circle(
            (px, py),
            aco["ring_outer_diameter"] / 2.0,
            facecolor="#a855f7",
            edgecolor="#d8b4fe",
            alpha=0.25,
            lw=1.3,
            zorder=5,
            label="PZ1 pocket",
        )
    )
    ax1.add_patch(Circle((0, port_y), aco["sound_port_diameter"] / 2.0, facecolor="#0f1419", edgecolor="#f472b6", lw=1.4, zorder=8))
    # Top SMD components
    for cname, cp in comp_polys.items():
        short = {"PZ_PAD_POS":"PZ+", "PZ_PAD_NEG":"PZ−"}.get(cname, cname.split("_")[0])
        color = "#60a5fa" if short.startswith("U") else ("#f97316" if short in ("L2", "Q1", "D1") else "#cbd5e1")
        draw_poly(ax1, cp, color, "#ffffff", lw=0.7, alpha=0.92, zorder=7)
        cx, cy = dim["components_top"][cname]["x"], dim["components_top"][cname]["y"]
        ax1.text(cx, cy, short, color="#0f172a", fontsize=5.8, fontweight="bold", ha="center", va="center", zorder=9)

    ax1.set_xlim(-19, 19)
    ax1.set_ylim(-19, 19)
    ax1.set_aspect("equal")
    ax1.grid(True, color="#334155", alpha=0.35, ls=":")
    ax1.tick_params(colors="#94a3b8", labelsize=8)
    ax1.set_xlabel("X (mm)", color="#94a3b8", fontsize=8)
    ax1.set_ylabel("Y (mm)", color="#94a3b8", fontsize=8)
    ax1.legend(loc="center left",bbox_to_anchor=(1.01,0.50), fontsize=6.5, facecolor="#0f1419", edgecolor="#334155", labelcolor="#e2e8f0")

    # Panel 2: Bottom Side View (CR2032 Clip + ISP Test Pads + four lock tracks)
    ax2 = fig.add_subplot(2, 2, 2, facecolor="#182028")
    ax2.set_title("2. Underside in top projection (not a wiring view)", color="#e2e8f0", fontsize=10.5)
    draw_poly(ax2, outer_full, "#2c3845", "#94a3b8", lw=1.4, zorder=1)
    draw_poly(ax2, inner_cav, "#334155", "#64748b", lw=0.8, alpha=0.7, zorder=2)
    draw_poly(ax2, pcb_poly, "#0f5132", "#34d399", lw=1.2, alpha=0.85, zorder=3)
    # CR2032 cell & metal clip wings
    ax2.add_patch(Circle((bat["center_x"], bat["center_y"]), bat["diameter"] / 2.0, facecolor="#94a3b8", edgecolor="#e2e8f0", alpha=0.85, lw=1.3, zorder=4))
    ax2.add_patch(Circle((bat["center_x"], bat["center_y"]), bat["neg_pad_diameter"] / 2.0, fill=False, edgecolor="#fbbf24", linestyle="--", lw=1.2, zorder=5))
    ax2.text(bat["center_x"], bat["center_y"], "CR2032\nØ20.0 x 3.2mm\n(- PCB Gold Pad)", color="#0f172a", fontsize=7.5, fontweight="bold", ha="center", va="center", zorder=6)
    for sx in (-bat["clip_pad_span_x"] / 2.0, bat["clip_pad_span_x"] / 2.0):
        pad_h=bat["clip_right_height"] if sx>0 else bat["clip_pad_height"]
        ax2.add_patch(Rectangle((sx - bat["clip_pad_width"] / 2.0, bat["center_y"] - pad_h / 2.0), bat["clip_pad_width"], pad_h, facecolor="#fbbf24", edgecolor="#fef08a", lw=0.9, zorder=5))
    # 5 ISP test pads (strictly outside antenna keepout and battery)
    ax2.add_patch(
        Rectangle(
            (pcb["antenna_keepout"]["x_min"], pcb["antenna_keepout"]["y_min"]),
            pcb["antenna_keepout"]["x_max"] - pcb["antenna_keepout"]["x_min"],
            pcb["antenna_keepout"]["y_max"] - pcb["antenna_keepout"]["y_min"],
            facecolor="#ef4444", edgecolor="#fca5a5", linestyle="--", alpha=0.18, lw=1.0, zorder=4,
        )
    )
    ax2.text(0.0, 11.2, "B.Cu 2.4GHz Keepout (No Copper / No Pads)", color="#fca5a5", fontsize=6.8, ha="center", va="center", zorder=5)
    for tp in dim["isp_test_pads_bottom"]:
        ax2.add_patch(Circle((tp["x"], tp["y"]), tp["d"] / 2.0, facecolor="#fbbf24", edgecolor="#ffffff", lw=0.8, zorder=6))
        tx_off = -1.6 if tp["x"] < 0 else 1.6
        ha = "right" if tp["x"] < 0 else "left"
        ax2.text(tp["x"] + tx_off, tp["y"], tp["name"].replace("TP_", ""), color="#fef08a", fontsize=6.0, ha=ha, va="center", zorder=7)
    for poly in posts:
        draw_poly(ax2,poly,"#ff8b3d","#fff4bc",lw=.75,alpha=.93,zorder=7)
    ax2.text(0,-18.0,"4 bayonet lugs  ·  10° clockwise viewed from rear",color="#ffd2a1",fontsize=7.5,ha="center")
    ax2.set_xlim(-19, 19)
    ax2.set_ylim(-19, 19)
    ax2.set_aspect("equal")
    ax2.grid(True, color="#334155", alpha=0.35, ls=":")
    ax2.tick_params(colors="#94a3b8", labelsize=8)
    ax2.set_xlabel("X (mm)", color="#94a3b8", fontsize=8)
    ax2.set_ylabel("Y (mm)", color="#94a3b8", fontsize=8)

    # Panel 3: Y-Z Vertical Cross-Section at X = 0 (Shows Exact Z Stackup & Helmholtz Cavity!)
    ax3 = fig.add_subplot(2, 2, 3, facecolor="#182028")
    ax3.set_title("3. Y-Z Center Cross-Section (X=0): Z-Stackup & acoustic chamber", color="#e2e8f0", fontsize=10.5)
    def draw_section(ax, axis, at):
        for name,flip,fc,ec in [("bottom",None,"#475569","#b3c1d9"),
                                   ("top",enc["total_height"],"#3966a1","#b4dbff")]:
            region=mesh_section(OUT_CAD/f"huang_tag_{name}_shell.stl",axis,at,flip)
            draw_poly(ax,region,fc,ec,lw=.75,zorder=3)
    draw_section(ax3,0,0)
    # PCB
    ax3.add_patch(Rectangle((-pcb["size_xy"] / 2, pcb["z_bottom"]), pcb["size_xy"], pcb["thickness"], facecolor="#10b981", edgecolor="#6ee7b7", lw=1.1))
    # CR2032
    ax3.add_patch(Rectangle((bat["center_y"] - bat["diameter"] / 2, pcb["z_bottom"] - bat["thickness"]), bat["diameter"], bat["thickness"], facecolor="#cbd5e1", edgecolor="#f8fafc", lw=1.0))
    ax3.text(bat["center_y"], pcb["z_bottom"] - bat["thickness"]/2, "CR2032 (3.2mm)", color="#0f172a", fontsize=7.5, fontweight="bold", ha="center", va="center")
    # Clip crossbar, shown at its conservative maximum envelope.
    ax3.add_patch(Rectangle((bat["center_y"]-4.6, pcb["z_bottom"]-bat["clip_total_height"]-bat["solder_z"]),
                            9.2, .21,facecolor="#94a3b8",edgecolor="#e2e8f0",lw=.65))
    # Piezo disc
    ax3.add_patch(Rectangle((py - aco["disc_diameter"] / 2, aco["z_piezo_bottom"]), aco["disc_diameter"], aco["disc_thickness"], facecolor="#f59e0b", edgecolor="#fef08a", lw=1.0))
    ax3.text(py, (aco["z_chamber_top"]+aco["z_piezo_top"])/2, f"Cavity · {f_helmholtz:.0f} Hz est.", color="#f472b6", fontsize=7.2, fontweight="bold", ha="center", va="center")
    # U1 CH592F
    u1 = dim["components_top"]["U1_CH592F"]
    ax3.add_patch(Rectangle((u1["y"] - u1["h"] / 2, pcb["z_top"]+pcb["top_solder_allowance"]), u1["h"], u1["z_height"], facecolor="#38bdf8", edgecolor="#e0f2fe", lw=0.9))
    ax3.text(u1["y"], pcb["z_top"] + 0.4, "CH592F", color="#0f172a", fontsize=6.5, fontweight="bold", ha="center", va="center")
    # Annotate sound port & antenna zone
    ax3.annotate(f"Sound Port Ø{aco['sound_port_diameter']}mm", xy=(port_y, enc["total_height"]), xytext=(port_y + 4.5, 9.7), arrowprops=dict(arrowstyle="->", color="#f472b6"), color="#f472b6", fontsize=8)
    ax3.annotate(f"{pcb['thickness']:.1f}mm PCB", xy=(11.0, pcb["z_bottom"]+.4), xytext=(12.2, 3.2), arrowprops=dict(arrowstyle="->", color="#34d399"), color="#34d399", fontsize=7.5)
    ax3.text(11.1, 6.4, "2.4GHz\nAnt Zone", color="#fca5a5", fontsize=7.2, ha="center")
    ax3.set_xlim(-19, 19)
    ax3.set_ylim(-0.8, 10.8)
    ax3.set_aspect("equal")
    ax3.grid(True, color="#334155", alpha=0.35, ls=":")
    ax3.tick_params(colors="#94a3b8", labelsize=8)
    ax3.set_xlabel("Y (mm)", color="#94a3b8", fontsize=8)
    ax3.set_ylabel("Z (mm)", color="#94a3b8", fontsize=8)

    # Panel 4: Engineering Scorecard & X-Z Cross Section through L2 Boost Inductor
    ax4 = fig.add_subplot(2, 2, 4, facecolor="#182028")
    ax4.set_title("4. X-Z Section at Y = 1.6 mm through L2", color="#e2e8f0", fontsize=10.5)
    draw_section(ax4,1,1.6)
    ax4.add_patch(Rectangle((-pcb["size_xy"] / 2, pcb["z_bottom"]), pcb["size_xy"], pcb["thickness"], facecolor="#10b981", edgecolor="#6ee7b7", lw=1.1))
    # Tallest component L2 (1.2mm FNR3012S) & C1 (0.80 mm)
    l2 = dim["components_top"]["L2_100uH_3012"]
    c1 = dim["components_top"]["C1_22uF_0603"]
    ax4.add_patch(Rectangle((l2["x"] - l2["w"] / 2, pcb["z_top"]+pcb["top_solder_allowance"]), l2["w"], l2["z_height"], facecolor="#f97316", edgecolor="#fed7aa", lw=1.0))
    ax4.text(l2["x"], pcb["z_top"] + 0.60, "L2\n1.2mm", color="#0f172a", fontsize=6.5, fontweight="bold", ha="center", va="center")
    ax4.add_patch(Rectangle((c1["x"] - c1["w"] / 2, pcb["z_top"]+pcb["top_solder_allowance"]), c1["w"], c1["z_height"], facecolor="#cbd5e1", edgecolor="#ffffff", lw=0.9))
    ax4.text(c1["x"], pcb["z_top"] + 0.40, "C1", color="#0f172a", fontsize=6.5, fontweight="bold", ha="center", va="center")
    # Summary badge
    status_lines = [
        f"PASS: Bottom STL Manifold ({stats_bot['triangles']} tris, closed)",
        f"PASS: Top STL Manifold ({stats_top['triangles']} tris, closed)",
        f"PASS: L2 Top = {pcb['z_top']+l2['z_height']+pcb['top_solder_allowance']:.2f}mm < Ceiling {aco['z_chamber_top']:.2f}mm (gap {aco['z_chamber_top']-(pcb['z_top']+l2['z_height']+pcb['top_solder_allowance']):.2f}mm)",
        f"PASS: CR2032 -> Antenna Keepout Gap = {bat_to_ant_gap:.2f}mm",
        "PASS: Asymmetric PCB keying blocks 180° and upside-down",
    ]
    ax4.text(
        -17.8, -1.0, "\n".join(status_lines),
        color="#86efac" if not errors else "#fca5a5",
        fontsize=7.3,
        family="monospace",
        va="top",
        bbox=dict(boxstyle="round,pad=0.4", facecolor="#0f1419", edgecolor="#334155"),
    )
    ax4.set_xlim(-19, 19)
    ax4.set_ylim(-5.5, 10.5)
    ax4.set_aspect("equal")
    ax4.grid(True, color="#334155", alpha=0.35, ls=":")
    ax4.tick_params(colors="#94a3b8", labelsize=8)
    ax4.set_xlabel("X (mm)", color="#94a3b8", fontsize=8)
    ax4.set_ylabel("Z (mm)", color="#94a3b8", fontsize=8)

    plt.tight_layout(rect=[0, 0, 1, 0.94])
    preview_path = OUT_CAD / "assembly_preview.png"
    fig.savefig(preview_path, facecolor=fig.get_facecolor())
    plt.close(fig)

    if errors:
        print("\n!!! COLLISION / VALIDATION ERRORS DETECTED !!!")
        for err in errors:
            print("  -", err)
        raise SystemExit(1)

    print(f"\nALL CHECKS PASSED! Generated STLs, STEP, FDM 3MF and preview ({preview_path}).")


if __name__ == "__main__":
    main()
