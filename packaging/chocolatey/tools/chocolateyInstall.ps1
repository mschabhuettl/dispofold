# Installs the Windows setup of the release (docs/release.md, Chocolatey); tools/chocolatey/update.sh sets URL and
# SHA-256 for each release.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'account.ps1')
# elevated with another account than the one signed in: said before and after the install, where it lands
$otherAccount = Get-InstallAccountWarning
if ($otherAccount) { Write-Warning $otherAccount }
# The program's window needs the WebView2 runtime (the dependency webview2-runtime installs it). Without it the
# setup's silent mode tries to install it itself and stops with exit code 3 when it cannot (up to 0.58 always, with
# exit code 2); said here in plain words before.
$webView2 = '{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}'
$registered = 'HKLM:\SOFTWARE\WOW6432Node\Microsoft\EdgeUpdate\Clients', 'HKLM:\SOFTWARE\Microsoft\EdgeUpdate\Clients',
  'HKCU:\SOFTWARE\Microsoft\EdgeUpdate\Clients' | Where-Object { (Get-ItemProperty "$_\$webView2" -ErrorAction SilentlyContinue).pv }
if (-not $registered) {
  throw 'The Microsoft Edge WebView2 runtime is missing; Dispofold needs it. Install it first (choco install webview2-runtime) and run this again.'
}
$packageArgs = @{
  packageName    = $env:ChocolateyPackageName
  fileType       = 'exe'
  url64bit       = 'https://github.com/mschabhuettl/dispofold/releases/download/v0.84.0/Dispofold-0.84.0-windows-setup.exe'
  checksum64     = '64FB3E896401ABEA2CD9A2568EB5A584351958FA5FEB50D126D10DED4AAF521B'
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
