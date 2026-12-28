"""Dimensioned, component-side installation diagram for PZ1. No mirroring."""
import json

import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
from matplotlib.patches import Circle, Rectangle, FancyBboxPatch, Polygon
from matplotlib.font_manager import FontProperties

from generate_kicad_and_jlcpcb import Board, dimensions, F, HERE, OUT, check
from verify_fabrication import parse, polygons
from verify_release import wire_fit

INK='#10273b'
MUTED='#485f70'
TEAL='#006c68'
RED='#d02737'
GOLD='#ffcb5c'
NIGHT='#141b29'
BLUE='#106568'
WHITE='#ffffff'
FONT=next((name for name in ('Microsoft YaHei','Noto Sans CJK SC','Source Han Sans CN','PingFang SC')
           if any(f.name==name for f in matplotlib.font_manager.fontManager.ttflist)),None)
if not FONT:
    raise RuntimeError('A CJK font is required to render the Chinese assembly guide.')


def label(ax,x,y,t,sz=13,c=INK,bold=False,align='left',z=15):
    return ax.text(x,y,t,fontsize=sz,color=c,fontproperties=FontProperties(
        family=FONT,weight='bold' if bold else 'normal',size=sz),
        ha=align,va='center',zorder=z)


def rounded(ax,xy,w,h,fc,r=.22,ec='none',z=4,lw=1):
    ax.add_patch(FancyBboxPatch(xy,w,h,
        boxstyle=f'round,pad=0,rounding_size={r}',fc=fc,ec=ec,lw=lw,zorder=z))


def panel(fig,bounds,x0,x1,y0,y1):
    ax=fig.add_axes(bounds)
    ax.set_xlim(x0,x1)
    ax.set_ylim(y0,y1)
    ax.set_axis_off()
    return ax


def main():
    d=dimensions()
    a=d['acoustics_piezo']
    b=Board(d)
    wires=json.loads((HERE.parents[1]/'3D/output/piezo_fit.json').read_bytes())
    wire_fit(b,a,wires)
    layers,_=parse(OUT/'HuangTag_Gerber.zip')
    fig=plt.figure(figsize=(15,10),dpi=185,facecolor='#f4f7f8')
    main=panel(fig,[0,0,1,1],0,150,0,100)
    label(main,6,94,'HUANG-TAG   /   R1.2D',14,TEAL,True)
    label(main,6,87.6,'蜂鸣片怎么接到主板上',29,INK,True)
    label(main,144,93.5,'PZ1   /   FUET    FT-15T-6.0A1-26',17,INK,True,'right')
    label(main,144,87.8,'立创商城  C56374388     ·     直径 15 mm     ·     带线款',14,MUTED,False,'right')
    main.plot([6,144],[83.5,83.5],color='#c4d2d7',lw=1)
    rounded(main,(5.5,12.5),68,67.5,WHITE,2.4)
    rounded(main,(76,12.5),68.5,67.5,WHITE,2.4)
    label(main,9.5,75.4,'01    元件面朝自己，天线朝上',17,INK,True)
    label(main,80,75.4,'02    只焊这两个方形金色焊盘',17,INK,True)
    board=panel(fig,[.052,.168,.42,.555],-14.9,14.9,-14.5,15)
    board.set_aspect('equal')
    outline=layers['gko']
    board.add_patch(Polygon(list(outline.exterior.coords),closed=True,fc=BLUE,ec='#073b42',lw=1.6))
    # Render the actual antenna outline and the component-side mask apertures.
    from shapely.geometry import box
    for g in polygons(layers['gtl'].intersection(box(-15,7.8,15,15))):
        board.add_patch(Polygon(list(g.exterior.coords),closed=True,fc='#58bda5',ec='none',zorder=2))
    label(board,0,10.05,'天线方向  ↑',13,'#ecfff7',True,'center')
    for p in b.pads.values():
        if p.layer!=F or not p.mask:
            continue
        x,y=p.pos
        board.add_patch(Rectangle((x-p.w/2,y-p.h/2),p.w,p.h,fc=GOLD,ec='none',zorder=3))
    for ref,sku in b.selection.items():
        if sku['mount']!='Top':
            continue
        key=next(k for k in d['components_top'] if k.startswith(ref+'_'))
        chip=d['components_top'][key]
        x,y=chip['x'],chip['y']
        w,h=chip['w'],chip['h']
        if chip['rotation_deg']%180:
            w,h=h,w
        if ref=='Q1':
            w=1.34
        color='#263747' if ref in ('U1','Q1','D1') else '#506170' if ref in ('L1','L2','Y1','R1','C6') else '#e4ccb1'
        rounded(board,(x-w/2,y-h/2),w,h,color,.12,ec='#123b40',lw=.6)
        if ref in ('L2','U1','Q1','Y1','D1'):
            label(board,x-(.18 if ref=='D1' else 0),y,ref,9.6 if ref!='Q1' else 7.8,WHITE,True,'center')
        if ref=='U1':
            board.add_patch(Circle((x-1.42,y+1.4),.15,fc=WHITE,zorder=8))
        if ref=='D1':
            board.add_patch(Rectangle((x+.85,y-h/2),.24,h,fc='#d0d5d7',zorder=9))
            label(board,x+1.2,y-1.52,'K',9.4,WHITE,True,'center')
    c=a['center_x'],a['center_y']
    board.add_patch(Circle(c,a['disc_diameter']/2,fc='#f2cd84',ec='#f9e3b2',lw=1.2,zorder=5))
    board.add_patch(Circle(c,5.5,fc='#fff2d6',ec='#d5a750',lw=1,ls='--',zorder=6))
    label(board,0,-5.4,'PZ1',21,INK,True,'center')
    label(board,0,-7.35,'黄铜面朝前壳',11,MUTED,False,'center')
    for idx,(key,color) in enumerate([('PZ+',RED),('PZ-',NIGHT)],1):
        lead=wires['leads'][key]['path_board_xy_z_above_board']
        x,y=zip(*[q[:2]for q in lead])
        board.plot(x,y,lw=6.9,color=WHITE,solid_capstyle='round',zorder=7)
        board.plot(x,y,lw=4.0,color=color,solid_capstyle='round',zorder=8)
        board.add_patch(Circle((x[0],y[0]),.35,fc=color,ec=WHITE,lw=1,zorder=9))
        x,y=x[-1],y[-1]
        check((x,y)==b.pads['PZ1.'+str(idx)].pos,'Lead mark')
        rounded(board,(x-.86,y-.86),1.72,1.72,GOLD,.14,WHITE,z=10,lw=1.25)
        board.add_patch(Circle((x,y),.28,fc=color,ec='none',zorder=11))
        cx,cy=((7.45,3.65) if idx==1 else (12.36,-5.5))
        label(board,cx,cy,('PZ+' if idx==1 else 'PZ−'),11.5,WHITE,True,'center')
    label(main,39.6,15.65,'俯视透视图   ·   引线位于圆片与主板之间',12,MUTED,False,'center')
    for y,c,pin,desc in ((67.9,RED,'红线    PZ1.1    /    PZ+','来自陶瓷面银电极，接 L2 左侧方盘。'),
                         (56.1,NIGHT,'黑线    PZ1.2    /    PZ−','来自黄铜基片，接 Q1 下方、D1 上方的方盘。')):
        rounded(main,(80,y-1.0),5,.83,c,.4)
        label(main,87.3,y-.5,pin,16,c,True)
        label(main,87.3,y-5.3,desc,13.4,MUTED)
    main.plot([80,140],[45.7,45.7],color='#dbe5e8',lw=1)
    label(main,80,41.6,'03    先比位置，再焊线，最后固定外圈',15.8,INK,True)
    # Section through the disc. Z is exaggerated for readability.
    ax=panel(fig,[.532,.179,.405,.192],0,60,0,19)
    for x,wid in [(1,8.5),(10.7,27.3)]:
        ax.add_patch(Rectangle((x,15.0),wid,2.8,fc='#94b1c6',ec='none'))
    for x in (2,34.8):
        ax.add_patch(Rectangle((x,10.85),3.0,4.2,fc='#94b1c6'))
        ax.add_patch(Rectangle((x,10.55),3.0,.38,fc=TEAL))
    ax.add_patch(Rectangle((2.3,9.35),35.2,1.2,fc='#eab456'))
    ax.add_patch(Rectangle((6.4,7.13),27.0,2.22,fc='#efe8d8',ec='#c5ad84',lw=.8))
    ax.add_patch(Rectangle((.5,.9),38,2.1,fc=BLUE))
    for xx in (6.6,36.8):
        ax.add_patch(Rectangle((xx-1.42,2.95),2.84,.49,fc=GOLD,zorder=3))
        ax.add_patch(Circle((xx,3.69),.65,fc='#91a2ae',zorder=4))
    ax.plot([4,3.1,3.1,6.6],[9.3,8.45,3.65,3.57],color=NIGHT,lw=3.0,solid_capstyle='round')
    ax.plot([29,30.5,31.8,36.8],[7.1,5.65,4.45,3.55],color=RED,lw=3.0,solid_capstyle='round')
    ax.add_patch(Circle((4,9.23),.45,fc='#91a2ae',zorder=4))
    ax.add_patch(Circle((29,7.17),.45,fc='#91a2ae',zorder=4))
    label(ax,20,12.8,'声腔',11.5,TEAL,True,'center')
    label(ax,42,16.3,'H 前壳',12,INK,True)
    label(ax,42,10.5,'黄铜基片',11.2,INK)
    label(ax,42,7.4,'陶瓷面',11.2,INK)
    label(ax,42,2,'PCB 元件面',11.2,INK,True)
    label(main,110.2,15.65,'方向示意   ·   胶只涂边缘，中央留空',12,MUTED,False,'center')
    label(main,6,7.0,'焊前取出电池并断电。',14.2,RED,True)
    label(main,30,7.0,'先试合再剪短引线，避免被夹。PZ+ 是脉冲节点，不接 3V3。',13,INK)
    label(main,144,7.0,'装配示意   /   不按图裁线',12,MUTED,False,'right')
    fig.savefig(HERE.parent/'docs/PZ1_wiring.png',dpi=180,facecolor=fig.get_facecolor())
    plt.close(fig)


if __name__=='__main__':
    main()
