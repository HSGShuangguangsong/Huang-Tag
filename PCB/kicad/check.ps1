# Check the published files without regenerating the design or overwriting reports.
$ErrorActionPreference = 'Stop'
$base = $PSScriptRoot
$work = Join-Path $base '.work'
$native = Join-Path $work 'k8\bin\kicad-cli.exe'
$oldModules = $env:PYTHONPATH
$oldConfig = $env:KICAD_CONFIG_HOME
$oldEncoding = $env:PYTHONIOENCODING
Push-Location -LiteralPath $base
try {
    if ($env:KICAD_CLI) {
        $native = $env:KICAD_CLI
    } elseif (-not (Test-Path -LiteralPath $native)) {
        $native = Join-Path $env:ProgramFiles 'KiCad\8.0\bin\kicad-cli.exe'
        if (-not (Test-Path -LiteralPath $native)) {
            $native = (Get-Command 'kicad-cli.exe' -CommandType Application).Source
        }
    }
    $checkDir = Join-Path $work 'check'
    [void][System.IO.Directory]::CreateDirectory($checkDir)
    if (Test-Path -LiteralPath '.work\modules\gerbonara') {
        $env:PYTHONPATH = "$work\modules;$oldModules"
    }
    $env:KICAD_CONFIG_HOME = "$work\config"
    $env:PYTHONIOENCODING = 'utf-8'
    python -B verify_kicad_archive.py --cli $native
    if ($LASTEXITCODE -ne 0) { throw 'Extracted KiCad project failed' }
    & $native pcb drc --all-track-errors --schematic-parity --exit-code-violations -o "$checkDir\drc.rpt" huang_tag.kicad_pcb
    if ($LASTEXITCODE -ne 0) { throw 'KiCad DRC failed' }
    & $native sch erc --exit-code-violations -o "$checkDir\erc.rpt" huang_tag.kicad_sch
    if ($LASTEXITCODE -ne 0) { throw 'KiCad ERC failed' }
    python -B verify_fabrication.py
    if ($LASTEXITCODE -ne 0) { throw 'Production ZIP readback failed' }
    python -B build_panel.py
    if ($LASTEXITCODE -ne 0) { throw 'Panel CAM verification failed' }
    python -B check_selection.py
    if ($LASTEXITCODE -ne 0) { throw 'LCSC selection failed' }
    python -B -m unittest -v test_fabrication test_selection
    if ($LASTEXITCODE -ne 0) { throw 'Regression tests failed' }
    python -B verify_release.py --check
    if ($LASTEXITCODE -ne 0) { throw 'Cross-project verification failed' }
    Write-Output 'Huang-Tag checks passed.'
} finally {
    $env:PYTHONPATH = $oldModules
    $env:KICAD_CONFIG_HOME = $oldConfig
    $env:PYTHONIOENCODING = $oldEncoding
    Pop-Location
}
