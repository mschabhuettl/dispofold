# Installs the Windows setup of the release (docs/release.md, Chocolatey); tools/chocolatey/update.sh sets URL and
# SHA-256 for each release.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'account.ps1')
# elevated with another account than the one signed in: said before and after the install, where it lands
$otherAccount = Get-InstallAccountWarning
if ($otherAccount) { Write-Warning $otherAccount }
$packageArgs = @{
  packageName    = $env:ChocolateyPackageName
  fileType       = 'exe'
  url64bit       = 'https://github.com/mschabhuettl/dispofold/releases/download/v0.57.0/Dispofold-0.57.0-windows-setup.exe'
  checksum64     = 'A4686D9E772A359CF0A9C7BBCB1ACC7529E0552E50059D28DDD02D3ADB5AD131'
  checksumType64 = 'sha256'
  silentArgs     = '/S'
  validExitCodes = @(0)
}
Install-ChocolateyPackage @packageArgs

# The setup installs for the account that runs it; its uninstall entry names the program folder. The marker there,
# next to runtime\, leaves the updates to Chocolatey: the program neither looks for nor installs its own
# (docs/desktop.md). The setup's uninstaller removes it again.
$entry = Get-ItemProperty 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\Dispofold' -ErrorAction SilentlyContinue
if (-not $entry) { throw 'no uninstall entry of the Dispofold setup after the install' }
$dir = Split-Path ($entry.UninstallString -replace '"', '')
if (-not (Test-Path (Join-Path $dir 'runtime'))) { throw "no Dispofold program in $dir" }
[IO.File]::WriteAllText((Join-Path $dir 'PACKAGE_MANAGER'), "choco upgrade dispofold`r`n")
if ($otherAccount) { Write-Warning $otherAccount }
