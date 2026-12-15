# Builds the MSIX package of Dispofold for the Microsoft Store from the portable ZIP of the same version
# (scripts/desktop/package.sh windows). Runs on Windows with the Windows SDK (makeappx, makepri) and Python 3.
# Usage: scripts/desktop/msix.ps1 -Zip <Dispofold-x.y.z-windows-portable.zip> -Version <x.y.z> -Out <file.msix>
# The package identity comes from the environment (MS_PACKAGE_IDENTITY_NAME, MS_PUBLISHER_ID,
# MS_PUBLISHER_DISPLAY_NAME, see scripts/desktop/msix-manifest.py); none of it is printed. The package is not signed:
# the Store signs it. The program folder is the one of the ZIP, without the PORTABLE marker (the data go to
# %LOCALAPPDATA%\Dispofold) and with the PACKAGE_MANAGER marker (empty first line: the Store brings the updates, the
# program never updates itself, docs/desktop.md).
param(
  [Parameter(Mandatory)] [string] $Zip,
  [Parameter(Mandatory)] [string] $Version,
  [Parameter(Mandatory)] [string] $Out
)
$ErrorActionPreference = 'Stop'
$root = Resolve-Path "$PSScriptRoot\..\.."
function Run($exe) { # Run <exe> <args...>: the last lines of its output, all of them when it fails
  $out = & $exe @args 2>&1
  if ($LASTEXITCODE -ne 0) { $out | Write-Host; throw "$(Split-Path -Leaf $exe) exit code $LASTEXITCODE" }
  $out | Select-Object -Last 3 | Write-Host
}
$sdk = (Get-ChildItem 'C:\Program Files (x86)\Windows Kits\10\bin\10.*\x64\makeappx.exe' | Sort-Object FullName |
  Select-Object -Last 1).DirectoryName
if (-not $sdk) { throw 'Windows SDK (makeappx.exe) not found' }

$work = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid())
try {
  Expand-Archive $Zip $work
  $pkg = Join-Path $work 'Dispofold'
  if (-not (Test-Path "$pkg\PORTABLE")) { throw "no PORTABLE marker in ${Zip}: not the portable ZIP?" }
  Remove-Item "$pkg\PORTABLE"
  [IO.File]::WriteAllText("$pkg\PACKAGE_MANAGER", "`r`n")
  Copy-Item -Recurse "$root\branding\msix\Assets" "$pkg\Assets"
  python "$root\scripts\desktop\msix-manifest.py" "$root\desktop-shell\windows\AppxManifest.xml" $Version "$pkg\AppxManifest.xml"
  if ($LASTEXITCODE -ne 0) { throw 'manifest not filled' }

  # resources.pri maps Assets\X.png to its scale and target size variants; indexed apart from the program files
  $pri = Join-Path $work 'pri'
  New-Item -ItemType Directory $pri | Out-Null
  Copy-Item -Recurse "$pkg\Assets", "$pkg\AppxManifest.xml" $pri
  Run "$sdk\makepri.exe" createconfig /cf "$work\priconfig.xml" /dq de-DE /o
  Run "$sdk\makepri.exe" new /pr $pri /cf "$work\priconfig.xml" /mn "$pri\AppxManifest.xml" /of "$pkg\resources.pri" /o

  New-Item -ItemType Directory -Force (Split-Path $Out) | Out-Null
  Run "$sdk\makeappx.exe" pack /d $pkg /p $Out /o
  "${Out}: $((Get-Item $Out).Length) bytes, $((Get-ChildItem -Recurse -File $pkg).Count) files"
} finally {
  Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue
}
