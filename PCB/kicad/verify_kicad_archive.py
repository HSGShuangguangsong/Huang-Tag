"""Verify the extracted KiCad project separately from the editor's working files."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
WORK = HERE / '.work'


def init_config(home):
    """Keep KiCad 8's first-run library setup out of unattended CLI jobs."""
    root = home / '8.0'
    root.mkdir(exist_ok=True, parents=True)
    for kind in ('fp', 'sym'):
        table = root / (kind + '-lib-table')
        if not table.exists():
            with table.open('x', encoding='utf8') as f:
                f.write(f'({kind}_lib_table\n  (version 7)\n)\n')


def verify(cli=None, publish=False):
    WORK.mkdir(exist_ok=True)
    if not cli:
        cli = os.getenv('KICAD_CLI') or shutil.which('kicad-cli')
    if not cli:
        installed = Path(os.getenv('ProgramFiles', 'C:/Program Files')) / 'KiCad/8.0/bin'
        cli = next((p / 'kicad-cli.exe' for p in (WORK / 'k8/bin', installed)
                    if (p / 'kicad-cli.exe').is_file()), None)
    if not cli:
        raise FileNotFoundError('Install KiCad 8 or set KICAD_CLI')
    home = WORK / 'config'
    init_config(home)
    env = {**os.environ, 'KICAD_CONFIG_HOME': str(home)}
    version = subprocess.check_output([cli, 'version'], env=env, encoding='utf8').strip()
    if not version.startswith('8.'):
        raise ValueError('This archive requires a KiCad 8 check')
    archive = HERE / 'HuangTag_KiCad8.zip'
    report = dict(KiCad=version, archive_sha256=hashlib.sha256(archive.read_bytes()).hexdigest())
    with TemporaryDirectory(dir=WORK) as tmp, ZipFile(archive) as source:
        folder = Path(tmp).resolve()
        names = source.namelist()
        if source.testzip() is not None or len(set(names)) != len(names) or len(names) != 20:
            raise ValueError('Damaged or incomplete KiCad archive')
        for name in names:
            target = (folder / name).resolve()
            if not target.is_relative_to(folder) or not (HERE / name).resolve().is_relative_to(HERE):
                raise ValueError('Unsafe archive path ' + name)
            data = source.read(name)
            if (HERE / name).read_bytes() != data:
                raise ValueError('KiCad ZIP differs from project at ' + name)
            target.parent.mkdir(exist_ok=True, parents=True)
            with target.open('xb') as f:
                f.write(data)
        report['matching_files'] = len(names)
        for typ, kind, options in [('pcb', 'drc', ['--all-track-errors', '--schematic-parity']),
                                   ('sch', 'erc', [])]:
            output = folder / (kind + '.rpt')
            result = subprocess.run(
                [cli, typ, kind, *options, '--exit-code-violations', '-o', output,
                 'huang_tag.kicad_' + typ], cwd=folder, capture_output=True, encoding='utf8',
                env=env)
            if result.returncode or not output.is_file():
                raise RuntimeError(f'KiCad {kind} exit {result.returncode} ' + result.stdout + result.stderr)
            report[kind] = 'passed'
        name = 'HuangTag_PZ1_D15_Wired.step'
        if (folder / name).read_bytes() != (HERE.parents[1] / '3D/output' / name).read_bytes():
            raise ValueError('Stale PZ1 STEP in the archive')
        report['wired_piezo_step'] = True
    if publish:
        (HERE / 'verification/kicad_archive.json').write_text(
            json.dumps(report, indent=2) + '\n', 'utf8', newline='\n')
    print('PASS KiCad', version, 'extracted archive DRC, ERC, 20 files and wired PZ1')
    return report


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--publish', action='store_true', help='Update verification/kicad_archive.json')
    parser.add_argument('--cli', help='KiCad 8 executable path')
    args = parser.parse_args()
    verify(args.cli, args.publish)
