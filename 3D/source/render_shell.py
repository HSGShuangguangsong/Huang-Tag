"""Render the finished STL pair and make a colour-study GLB. Does not modify print geometry."""
from pathlib import Path
import argparse, json, math
import numpy as np
import trimesh
from tempfile import TemporaryDirectory

HERE=Path(__file__).resolve().parent
from slim_profile import profile, MARK
HEIGHT=profile()['enclosure']['total_height']
FINISH={ # albedo (linear), roughness, metallic
    'Base':([.46,.51,.62],.32,.24),
    'Cover':([.61,.67,.77],.27,.41),
    'Mark':([.17,.25,.41],.105,.84),
    'Dot':([.37,.48,.68],.28,.52),
    'Chamfer':([.49,.60,.76],.23,.6),
}


def pieces(folder):
    for part in ['bottom','top']:
        m=trimesh.load_mesh(folder/('huang_tag_'+part+'_shell.stl'))
        assert m.is_volume and m.body_count==1
        if part=='bottom':
            yield 'Base',trimesh.graph.smooth_shade(m,angle=.54,facet_minarea=None)
            continue
        m.apply_transform([[1,0,0,0],[0,-1,0,0],[0,0,-1,HEIGHT],[0,0,0,1]])
        centers=m.triangles_center
        z=centers[:,2]
        h=(z > HEIGHT-MARK-.001)&(z < HEIGHT-.0001)&(abs(centers[:,1])<7)&(abs(centers[:,0])<5)
        dot=(z > HEIGHT-.101)&(z < HEIGHT-.0001)&(centers[:,1]>10)&(abs(centers[:,0])<1)
        mark=h&(abs(z-(HEIGHT-MARK))<1.e-5)
        for name,sel in zip(['Cover','Mark','Dot','Chamfer'],[~(h|dot),mark,dot,h&~mark]):
            obj=m.submesh([np.nonzero(sel)[0]],append=True,repair=False)
            yield name,trimesh.graph.smooth_shade(obj,angle=.54,facet_minarea=None)


def export_glb(folder,objects):
    scene=trimesh.Scene()
    for label,source in objects:
        obj=source.copy()
        c,r,m=FINISH[label]
        mat=trimesh.visual.material.PBRMaterial(name=label,baseColorFactor=np.array(c+[1.0]),
                                              roughnessFactor=r, metallicFactor=m)
        obj.visual=trimesh.visual.TextureVisuals(material=mat)
        # glTF uses metres and Y-up. Default camera sees the engraved face.
        obj.apply_transform([[.001,0,0,0],[0,.001,0,0],[0,0,.001,-HEIGHT*.0005],[0,0,0,1]])
        scene.add_geometry(obj, node_name=label,geom_name=label)
    (folder/'HuangTag.glb').write_bytes(trimesh.exchange.gltf.export_glb(scene,include_normals=True))


def render(root,objects,settings):
    import mitsuba as mi
    mi.set_variant('scalar_rgb')
    tr=mi.ScalarTransform4f
    rgb=lambda x:dict(type='rgb',value=list(x))
    width=settings.width
    with TemporaryDirectory(dir=root) as tmp:
        common={'type':'scene','integrator':{'type':'path','hide_emitters':True,'max_depth':6,'rr_depth':4}}
        for name,m in objects:
            p=Path(tmp)/(name+'.ply')
            p.write_bytes(trimesh.exchange.ply.export_ply(m,vertex_normal=True,include_attributes=False))
            col,rough,metal=FINISH[name]
            common[name]=dict(type='ply', filename=str(p.resolve()),face_normals=False,
                        bsdf=dict(type='principled',base_color=rgb(col),roughness=rough,metallic=metal))
        common['floor']=dict(type='rectangle',to_world=tr.translate([0,0,-.03])@tr.scale(400),
                          bsdf=dict(type='diffuse',reflectance=rgb((.011,.016,.028))))
        def softbox(name,pos,aim,size,c,rotation=0):
            common[name]=dict(type='rectangle',to_world=tr.look_at(origin=pos,target=aim,up=[0,1,0])@
                          tr.rotate([0,0,1],rotation)@tr.scale([*size,1]),
                          emitter=dict(type='area',radiance=rgb(c)))
        softbox('key',[-30,32,41],[0,0,4],[17,20],[4.65,5.0,5.45],-22)
        softbox('rim',[36,20,24],[0,0,6],[4,30],[3.0,3.8,5.6],-5)
        softbox('strip',[-38,-18,19],[0,0,3],[5,19],[2.9,3.2,3.7],14)
        softbox('back',[-6,40,24],[0,0,3],[25,4],[5.8,6.2,6.9],0)
        softbox('fill',[8,-37,23],[0,0,4],[17,8],[1.36,1.41,1.62],-20)
        # Thin reflection stripe on the enamel of the engraved H.
        softbox('ribbon',[0,9.6,65],[0,0,5],[14,.76],[5,5.1,5.6],-32)
        common['ambient']=dict(type='constant',radiance=rgb((.082,.10,.132)))
        softbox('toplight',[-10,18,29],[0,6,4],[13.5,4.4],[3.8,4.1,4.4],-7)
        for name,eye,up,w,h in [
            ('front',[0,-24,161],[0,1,0],46,1.0),
            ('angle',[61,-99,102],[0,0,1],58,.82),
        ]:
            if settings.view not in (name,'both'):
                continue
            scene=common.copy()
            if name=='angle':
                # Keep a diagonal highlight visible from the lower camera as well.
                scene['toplight']=dict(common['toplight'],to_world=tr.look_at(origin=[3,31,24],target=[2,6,4],up=[0,1,0])@tr.scale([10,4,1]))
                scene['key']=dict(common['key'],to_world=tr.look_at(origin=[-38,6,47],target=[0,0,4],up=[0,1,0])@tr.scale([12,21,1]))
                scene['ribbon']=dict(common['ribbon'],to_world=tr.look_at(origin=[-24,41.3,46],target=[0,1.7,HEIGHT],up=[0,1,0])@tr.rotate([0,0,1],-45)@tr.scale([21,1.03,1]))
            target=[0,0,HEIGHT/2]
            scene['sensor']=dict(type='perspective',fov=math.degrees(2*math.atan(w/(2*math.dist(eye,target)))),
                fov_axis='x',to_world=tr.look_at(origin=eye,target=target,up=up),
                sampler=dict(type='multijitter', sample_count=settings.spp),
                film=dict(type='hdrfilm',width=width,height=int(width*h),rfilter=dict(type='gaussian',stddev=.65)))
            image=np.array(mi.render(mi.load_dict(scene),spp=settings.spp,seed=47))
            # Soft highlight roll-off. Keep the cool grey of the physical samples.
            image=np.maximum(0,image)
            image=image*(1.39+image*.032)/(1+1.1*image)
            path=root/('HuangTag_'+name+'.png')
            mi.util.write_bitmap(str(path),image,write_async=False)
            print('Rendered',path,flush=True)


if __name__=='__main__':
    cli=argparse.ArgumentParser()
    cli.add_argument('--folder',type=Path,default=HERE.parent/'output')
    cli.add_argument('--width',type=int,default=1500)
    cli.add_argument('--spp',type=int,default=96)
    cli.add_argument('--view',choices=['angle','front','both','none'],default='both')
    args=cli.parse_args()
    objects=list(pieces(args.folder))
    export_glb(args.folder,objects)
    if args.view!='none':
        render(args.folder,objects,args)

