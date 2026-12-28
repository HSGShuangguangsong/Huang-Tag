"""Replay the archived openEMS 0.37 IFA simulations. Inputs are in verification/rf_ports.zip.

No solver is needed for replay. To run one full simulation independently, extract its
folder, run openEMS case.xml in that folder, then pass the folder to --ports.
Only relative matching trends at the stated port are modelled; these are not RSSI data.
"""
import argparse
import base64
import hashlib
import io
import json
from pathlib import Path
import re
import struct
from xml.etree import ElementTree as ET
from zipfile import ZipFile
import zlib

import numpy as np

HERE = Path(__file__).resolve().parent
RF = HERE / 'verification' / 'rf_ports.zip'
REPORT = RF.with_name('rf_screen.json')
FREQ = np.arange(2402, 2481, 2)
CASES = ('edge_C', 'edge_D', 'edge_C_fine', 'edge_D_fine',
         'edge_D_low', 'edge_D_high', 'feed_C', 'feed_D', 'feed_short', 'feed_long')


def require(ok, message):
    if not ok:
        raise ValueError(message)


def spectrum(voltage, current):
    def fourier(raw):
        # Yee staggering matters. Voltage and current probes have different time origins.
        t, signal = np.loadtxt(io.BytesIO(raw), comments='%').T
        dt = t[1] - t[0]
        require(len(t) > 160 and dt > 0 and np.allclose(np.diff(t), dt, rtol=1e-5, atol=1e-18),
                'Invalid or truncated openEMS time samples')
        return dt * (np.exp(-2j * np.pi * FREQ[:, None] * 1e6 * t) @ signal)
    u, i = fourier(voltage), fourier(current)
    gamma = (u - 50*i) / (u + 50*i)
    db = 20 * np.log10(np.abs(gamma))
    require(np.isfinite(db).all() and db.max() < 0, 'Invalid reflection coefficient')
    return dict(s11_db=np.round(db, 3).tolist(), s11_at_2440_db=round(float(db[19]), 3),
                worst_db=round(float(db.max()), 3), worst_mhz=int(FREQ[db.argmax()]))


def unpack_mesh(data):
    """Read the zlib binary point and PEC line arrays written by openEMS --debug-PEC."""
    root = ET.fromstring(data)
    blocks = root.find('AppendedData').text.strip()[1:]

    def values(path, dtype):
        src = blocks[int(root.find(path).get('offset')):]
        count = struct.unpack_from('<I', base64.b64decode(src[:8]))[0]
        end = ((count+3)*4 + 2)//3 * 4
        sizes = struct.unpack('<' + 'I'*(count+3), base64.b64decode(src[:end]))[3:]
        payload = base64.b64decode(src[end:end + (sum(sizes)+2)//3*4])
        pieces, start = [], 0
        for size in sizes:
            pieces.append(zlib.decompress(payload[start:start+size]))
            start += size
        return np.frombuffer(b''.join(pieces), dtype)

    points = values('.//Points/DataArray', '<f4').reshape(-1, 3)
    lines = values('.//Lines/DataArray', '<i8').reshape(-1, 2)
    return np.round(points.astype(float)*1000, 4), lines


def check_mesh(data, port, short_x, tip_x):
    pts, lines = unpack_mesh(data)
    near = lambda x, y: np.linalg.norm(pts - [x, y, 0], axis=1)
    source = int(near(*port).argmin())
    require(near(*port)[source] < .001, 'Port missing from simulated copper mesh')
    adj = [[] for _ in pts]
    for i, j in lines:
        adj[i].append(j)
        adj[j].append(i)
    for cut in (False, True):
        # Remove only the vertical IFA short above the board ground boundary.
        omit = (np.abs(pts[:, 0]-short_x) < .32) & (pts[:, 1] > 8) & (pts[:, 1] < 10)
        pending = [source]
        seen = {source}
        while pending:
            for n in adj[pending.pop()]:
                if n not in seen and not (cut and omit[n]):
                    pending.append(n)
                    seen.add(n)
        ids = list(seen)
        require(near(tip_x, 10.05)[ids].min() < .31, 'Disconnected IFA tip in mesh')
        require(bool((pts[ids, 2] < -.05).any()) != cut, 'Unexpected short/open in solver mesh')
    return len(lines)


def replay():
    results = {}
    with ZipFile(RF) as z:
        require(not z.testzip(), 'Bad openEMS archive')
        for case in CASES:
            def read(name):
                return z.read(f'{case}/{name}')
            log = read('solver.log').decode('utf8')
            require('Warning:' not in log and 'end-criteria of' in log, 'Solver warnings or incomplete run '+case)
            xml = ET.fromstring(read('case.xml'))
            probe = xml.find(".//ProbeBox[@Name='ut']/Primitives/Box/P2")
            port = [float(probe.get(k)) for k in 'XY']
            old = case in ('edge_C','edge_C_fine','feed_C')
            short = 6.52 if old else 5.10
            tip = {'feed_long': -3.70, 'feed_short': -4.60}.get(case, -7.10 if old else -4.15)
            require(port == ([-.725, 6.74] if case.startswith('feed') else [3.39, 7.8]), 'Port moved')
            lines = check_mesh(read('PEC_dump.vtp'), port, short, tip)
            material = {node.get('Name'): float(node.find('Property').get('Epsilon'))
                        for node in xml.findall('.//Material')}
            results[case] = dict(port_xy_mm=port, short_x_mm=short, tip_x_mm=tip, er=material,
                                 core_mm=-float(xml.find(".//ProbeBox[@Name='ut']/Primitives/Box/P1").get('Z')),
                                 mesh_pec_lines=lines, verified_ifa_short=True,
                                 steps=int(re.search(r'Time for (\d+) iterations', log)[1]),
                                 **spectrum(read('ut'), read('it')))
    return dict(revision='R1.2D', solver='openEMS 0.37.0', impedance_ohm=50,
                type='Simulated S11 only. No measured range, gain, power or battery life.',
                archive_sha256=hashlib.sha256(RF.read_bytes()).hexdigest(),
                frequencies_mhz=FREQ.tolist(), cases=results)


def verify(board):
    expected = [(.45,(3.39,6.69),(3.39,12.35)), (.55,(5.1,7.61),(5.1,12.35)),
                (.55,(5.1,12.35),(3.39,12.35)), (.55,(3.39,12.35),(-9.8,12.35)),
                (.55,(-9.8,12.35),(-9.8,10.05)), (.55,(-9.8,10.05),(-4.15,10.05))]
    tracks = [(t.width,t.start,t.end) for t in board.tracks if t.net == 'RF_FEED']
    ctrl = [(.20,(-.725,6.6),(-.27,6.6)), (.20,(-.27,6.6),(-.18,6.69)),
            (.32,(-.18,6.69),(2.53,6.69)), (.35,(2.53,6.69),(2.53,7.43))]
    require([(t.width,t.start,t.end) for t in board.tracks if t.net == 'RF_ANT'] == ctrl,
            'RF feed geometry changed')
    require({(5.8,6.89),(4.72,6.83),(1.1,7.4),(1.93,6.06)} <=
            {v.pos for v in board.vias if v.net=='GND'}, 'Return via moved')
    require(tracks == expected and board.parts['NT1'].pos == (5.1,7.25), 'IFA geometry changed')
    require(board.pads['U1.21'].pos == (-.725,6.6) and board.pads['C6.1'].pos == (2.53,6.69),
            'Retest changed feed')
    require(board.d['pcb']['antenna_keepout']['y_min'] == 7.8 and board.d['pcb']['thickness'] == .6,
            'Retest changed board')
    data = replay()
    require(data == json.loads(REPORT.read_bytes()), 'Stale RF report')
    return data


if __name__ == '__main__':
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument('--ports', type=Path, help='Read a new pair of ut and it traces')
    args.add_argument('--publish', action='store_true', help='Save the archived waveforms analysis')
    opts = args.parse_args()
    if opts.ports:
        print(json.dumps(spectrum((opts.ports/'ut').read_bytes(), (opts.ports/'it').read_bytes())))
    else:
        from generate_kicad_and_jlcpcb import Board, dimensions
        if opts.publish:
            REPORT.write_text(json.dumps(replay(), indent=2)+'\n', encoding='utf8', newline='\n')
        report = verify(Board(dimensions()))
        print('PASS 10 solver meshes and 40 BLE channel centres per case')
        for key, row in report['cases'].items():
            print(key, row['s11_at_2440_db'], row['worst_db'], row['worst_mhz'])
