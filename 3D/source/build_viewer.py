"""Package the exported GLB buffers in a self-contained WebGL 2 viewer."""
import base64
import json
import struct
from pathlib import Path

HERE = Path(__file__).resolve().parent
OUT = HERE.parent / 'output'


def build():
    glb = (OUT / 'HuangTag.glb').read_bytes()
    magic, version, size, json_size, kind = struct.unpack_from('<4sIII4s', glb)
    assert (magic, version, size, kind) == (b'glTF', 2, len(glb), b'JSON')
    scene = json.loads(glb[20:20 + json_size])
    length, kind = struct.unpack_from('<I4s', glb, 20 + json_size)
    data = glb[28 + json_size:]
    assert kind == b'BIN\0' and len(data) == length
    assert all(not set(node).intersection(('matrix', 'rotation', 'translation', 'scale'))
               for node in scene['nodes'])

    def locate(index, dtype, shape):
        a = scene['accessors'][index]
        v = scene['bufferViews'][a['bufferView']]
        assert (a['componentType'], a['type']) == (dtype, shape)
        assert 'byteStride' not in v and v['buffer'] == 0
        return v.get('byteOffset', 0) + a.get('byteOffset', 0)

    meshes = []
    for mesh in scene['meshes']:
        prim, = mesh['primitives']
        attr = prim['attributes']
        idx = prim['indices']
        meshes.append([mesh['name'], locate(attr['POSITION'], 5126, 'VEC3'),
                       locate(attr['NORMAL'], 5126, 'VEC3'), locate(idx, 5125, 'SCALAR'),
                       scene['accessors'][idx]['count']])
    assert [m[0] for m in meshes] == ['Base', 'Cover', 'Mark', 'Dot', 'Chamfer']
    source = (HERE / 'viewer.html').read_text('utf-8')
    source = source.replace('/*MESHES*/[]', json.dumps(meshes))
    lock = json.loads((OUT / 'lock_report.json').read_bytes())['smooth']
    travel = lock['detent_travel_per_0_2_deg_mm']
    assert len(travel) == 51 and travel[0] == travel[-1] == 0
    source = source.replace('/*TRAVEL*/[]', json.dumps(travel))
    source = source.replace('/*BUFFER*/', base64.b64encode(data).decode())
    target = HERE.parent / 'HuangTag_3D.html'
    target.write_text(source, encoding='utf-8')
    print(f'{target.name}   {sum(m[-1] for m in meshes)//3} triangles')


if __name__ == '__main__':
    build()
