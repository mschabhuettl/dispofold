# Runs the uninstaller of the Windows setup silently (docs/release.md, Chocolatey). The data (daten\, versionen\) stay.
$ErrorActionPreference = 'Stop'
$entry = Get-ItemProperty 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\Dispofold' -ErrorAction SilentlyContinue
if (-not $entry) { Write-Warning 'Dispofold is not installed for this account (no uninstall entry)'; return }
$uninstaller = $entry.UninstallString -replace '"', ''
# the uninstaller of setups up to 0.57 leaves the marker of chocolateyInstall.ps1 behind
Remove-Item (Join-Path (Split-Path $uninstaller) 'PACKAGE_MANAGER') -ErrorAction SilentlyContinue
Uninstall-ChocolateyPackage -PackageName $env:ChocolateyPackageName -FileType 'exe' -SilentArgs '/S' -File $uninstaller -ValidExitCodes @(0)
# the NSIS uninstaller copies itself to the temporary folder and goes on from there
for ($i = 0; $i -lt 120 -and (Test-Path $uninstaller); $i++) { Start-Sleep 1 }
if (Test-Path $uninstaller) { throw 'the uninstaller did not finish within 2 minutes' }
