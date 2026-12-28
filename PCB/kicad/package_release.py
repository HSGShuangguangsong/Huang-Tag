"""Build a hardware-only archive and test a fresh extraction before replacing it."""
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

K = Path(__file__).resolve().parent
ROOT = K.parents[1]
TARGET = K.parent / 'HuangTag_R12D.zip'


def inventory():
    # Do not publish editor backups, temporary imports, local environments or binaries.
    groups = {
        'PCB': 'HuangTag.eprj2 HuangTag_LCSC.csv',
        'PCB/docs': 'hardware_design_and_bom.md PZ1_wiring.png antenna.md',
        'PCB/jlcpcb': '''README_JLCPCB.md HuangTag_Gerber.zip gerber_preview.png
            BOM_JLCPCB.csv CPL_JLCPCB.csv BOM_JLCPCB_BothSides.csv CPL_JLCPCB_BothSides.csv''',
        'PCB/jlcpcb/Panel_2x2': 'HuangTag_2x2_Gerber.zip BOM_2x2_Top.csv CPL_2x2_Top.csv panel_preview.png',
        'PCB/kicad': '''build_panel.py README.md requirements.txt check.ps1 check_selection.py
            draw_piezo.py fill_board.py generate_kicad_and_jlcpcb.py generate_kicad_project.py
            package_release.py test_fabrication.py test_selection.py verify_assembly.py
            verify_fabrication.py verify_models.py verify_native.py verify_release.py verify_rf.py
            verify_kicad_archive.py board_outline.dxf bom.csv HuangTag_KiCad8.zip''',
        'PCB/kicad/verification': '''panel.json rf_screen.json rf_ports.zip assembly_preview.png cad_sync.txt drc.rpt easyeda.json
            erc.rpt fabrication.json firmware_pins_R11.json fit.json kicad_archive.json
            model_fit.json nets.xml parts.json positions.csv release.json schematic.pdf
            schematic_JLCEDA.png tests.txt''',
        '3D': 'README.md HuangTag_print.3mf HuangTag_3D.html',
        '3D/output': '''assembly_preview.png fit_report.json HuangTag.glb HuangTag.step
            HuangTag_angle.png HuangTag_front.png HuangTag_PZ1_D15_Wired.step
            huang_tag_bottom_shell.stl huang_tag_pcb_dummy.stl huang_tag_top_shell.stl
            lock_report.json piezo_fit.json print_report.json
            FDM/huang_tag_top_shell.stl FDM/huang_tag_bottom_shell.stl''',
        '3D/source': '''build_viewer.py dimensions.json generate_cad_and_pcb_sync.py
            huang_tag_enclosure.scad piezo_assembly.py render_shell.py requirements.txt
            shell_model.py slim_profile.py verify_lock.py verify_prints.py viewer.html''',
    }
    files = {f'{base}/{name}' for base, names in groups.items() for name in names.split()}
    for path, dest in [('PCB/kicad/HuangTag_KiCad8.zip', 'PCB/kicad'),
                       ('PCB/jlcpcb/HuangTag_Gerber.zip', 'PCB/jlcpcb/gerbers')]:
        with ZipFile(ROOT / path) as embedded:
            for name in embedded.namelist():
                item = f'{dest}/{name}'
                if (not (ROOT / item).resolve().is_relative_to(ROOT / dest)
                        or embedded.read(name) != (ROOT / item).read_bytes()):
                    raise ValueError(item)
                files.add(item)
    return {key: (ROOT / key).read_bytes() for key in sorted(files)}


def digest(data):
    return hashlib.sha256(data).hexdigest()


def test_extraction(archive, files, dest):
    with ZipFile(archive) as z:
        if z.testzip() is not None or z.namelist() != list(files):
            raise ValueError('ZIP inventory or CRC failure')
        for name, data in files.items():
            path = (dest / name).resolve()
            if not path.is_relative_to(dest) or z.read(name) != data:
                raise ValueError(name)
            path.parent.mkdir(parents=True, exist_ok=True)
            with path.open('xb') as f:
                f.write(z.read(name))
    for row in (dest / 'SHA256SUMS.txt').read_text('utf8').splitlines():
        expected, name = row.split('  ', 1)
        if digest((dest / name).read_bytes()) != expected:
            raise ValueError('Digest mismatch ' + name)
    for doc in dest.rglob('*.md'):
        for link in re.findall(r'\]\(([^)]+)\)', doc.read_text('utf8')):
            if link.startswith(('https://', 'http://', '#')):
                continue
            path = (doc.parent / link.split('#')[0]).resolve()
            if not path.is_relative_to(dest) or not path.exists():
                raise FileNotFoundError(f'{doc.name} -> {link}')
    # Scripts are the verified copies of this project's own source files.
    env = {**os.environ, 'PYTHONIOENCODING': 'utf8', 'PYTHONUTF8': '1'}
    local_cli = K / '.work/k8/bin/kicad-cli.exe'
    if local_cli.exists():
        env.setdefault('KICAD_CLI', str(local_cli))
    k = dest / 'PCB/kicad'
    for command in [['verify_kicad_archive.py'], ['verify_fabrication.py'], ['build_panel.py'],
                    ['check_selection.py'], ['-m', 'unittest', 'test_fabrication', 'test_selection'],
                    ['verify_release.py', '--check']]:
        subprocess.run([sys.executable, '-B', *command], cwd=k, env=env, check=True)
    viewer = dest / '3D/HuangTag_3D.html'
    before = viewer.read_text('utf8')
    subprocess.run([sys.executable, '-B', 'build_viewer.py'], cwd=dest / '3D/source',
                   env=env, check=True)
    if viewer.read_text('utf8') != before:
        raise ValueError('Offline viewer differs from the included GLB and lock travel')


def main():
    work = K / '.work'
    work.mkdir(exist_ok=True)
    with TemporaryDirectory(dir=work) as folder:
        tmp = Path(folder).resolve()
        files = {'使用说明.txt': (
            'Huang-Tag R1.2D  |  硬件与配套外壳  |  首板验证版\n\n'
            '1. 查看整板请用嘉立创 EDA 专业版直接打开 PCB/HuangTag.eprj2。\n'
            '2. 标准型顶面 SMT 请用 PCB/jlcpcb/Panel_2x2/ 内的 Gerber ZIP、BOM 和 CPL。每拼 4 块、64 颗，禁止再次阵列。\n'
            '3. 只打单块裸板才上传 PCB/jlcpcb/HuangTag_Gerber.zip。单板与四拼不能混用。板厚 0.60 mm，绿油沉金。\n'
            '   先看 PCB/jlcpcb/README_JLCPCB.md，确认薄板载具、QFN 盘中孔、分板和极性。商城表 PCB/HuangTag_LCSC.csv 只用于采购。\n'
            '4. 蜂鸣片选带线 FT-15T-6.0A1-26（C56374388），红接 PZ+，黑接 PZ−，需手焊。\n'
            '   先看 PCB/docs/PZ1_wiring.png 和 PCB/docs/hardware_design_and_bom.md。CR2032 另购。\n'
            '5. 打印使用 3D/HuangTag_print.3mf，配合 3D/README.md 装配。勿混用旧版前壳。\n'
            '   浏览器离线查看 3D/HuangTag_3D.html。闭合前先量线径、焊点高度并试合。\n'
            '6. 检验结果见 PCB/kicad/verification/release.json。尚未完成首板上电、烧录、射频、响度或耐久实测。\n'
            '   首烧用完整仓库中的 USB HEX，硬件包不含手机软件和固件。烧录点严禁接 USB 5 V。\n'
            '7. SHA256SUMS.txt 列出本包中其余文件的 SHA-256。\n'
        ).replace('\n', '\r\n').encode('utf-8-sig'), **inventory()}
        files['SHA256SUMS.txt'] = ''.join(f'{digest(data)}  {name}\n'
                                           for name, data in files.items()).encode('utf8')
        archive = tmp / TARGET.name
        with ZipFile(archive, 'w') as z:
            for name, data in files.items():
                z.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED, compresslevel=9)
        test_extraction(archive, files, tmp / 'unpacked')
        if not TARGET.exists() or TARGET.read_bytes() != archive.read_bytes():
            os.replace(archive, TARGET)
        print('PASS', TARGET.name, len(files), 'files', TARGET.stat().st_size, 'bytes',
              digest(TARGET.read_bytes()))


if __name__ == '__main__':
    main()
