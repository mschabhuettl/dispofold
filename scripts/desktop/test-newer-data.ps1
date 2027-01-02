# Checks that the finished program refuses data a newer version has stored (docs/betrieb.md, "Update"): raises the
# format of the stored master data in the data folder of an earlier self-test to 5, starts the program on it in
# self-test mode (a refused start goes into the result with the text of the window, no window waits for a click) and
# expects exit code 1, the reason in the result and in the log of the app, and the database as it was.
# Usage: scripts/desktop/test-newer-data.ps1 -Program <dispofold.exe> -Earlier <result.json> -Data <its data folder>
#          -Out <new folder> [-ProgramDir <folder with runtime and app, default: that of the program>]
# DISPOFOLD_SELFTEST_PASSWORD: the password of the earlier self-test. Changes the data folder. Runs on Linux as well.
# Opens the database with the H2 and the Java of the program, without a download.
#Requires -Version 7
param(
  [Parameter(Mandatory)] [string] $Program,
  [Parameter(Mandatory)] [string] $Earlier,
  [Parameter(Mandatory)] [string] $Data,
  [Parameter(Mandatory)] [string] $Out,
  [string] $ProgramDir = (Split-Path -Parent $Program)
)
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory $Out | Out-Null
$java = Join-Path $ProgramDir 'runtime' 'bin' ($IsWindows ? 'java.exe' : 'java')
$h2 = @(Get-ChildItem (Join-Path $ProgramDir 'app' 'app' 'lib' 'main') -Filter 'com.h2database.h2-*.jar')
if ($h2.Count -ne 1) { throw "not one H2 in the program: [$($h2.Name)]" }
$db = Join-Path $Data 'daten' 'db'

# the password of the database (DatabaseKey.derive): "<file password> <user password>"
$salt = [Convert]::FromHexString((Get-Content -Raw (Join-Path $db 'dispofold.salt')).Trim())
$key = [Convert]::ToHexString([Security.Cryptography.Rfc2898DeriveBytes]::Pbkdf2(
    $env:DISPOFOLD_SELFTEST_PASSWORD, $salt, 600000, [Security.Cryptography.HashAlgorithmName]::SHA256, 64)).ToLower()
$dbPassword = $key.Substring(0, 64) + ' ' + $key.Substring(64)
$url = 'jdbc:h2:file:' + $db.Replace('\', '/') + '/dispofold;CIPHER=AES;IFEXISTS=TRUE'

function Sql($sql) {
  $text = (& $java -cp $h2[0].FullName org.h2.tools.Shell -url $url -user sa -password $dbPassword -sql $sql 2>&1 | Out-String).Trim()
  # the shell of H2 ends with 0 after an error as well
  if ($LASTEXITCODE -ne 0 -or $text -match '(?m)^(Error|Exception)') { throw "database, $sql (exit code ${LASTEXITCODE}): $text" }
  $text
}
# the version in the stored master data, out of the table the shell of H2 prints (column name, row, count)
function StoredVersion {
  $text = Sql 'select substring(doc, 1, 45) as head from dataset'
  if ($text -notmatch '"version":(\d+),') { throw "no version in the stored master data: $text" }
  $Matches[1]
}
function Dump($name) { # the whole database as SQL; returns its SHA-256
  $file = (Join-Path $Out $name).Replace('\', '/')
  Sql "script simple to '$file'" | Out-Null
  (Get-FileHash $file).Hash
}
function Refusals { @(Get-ChildItem (Join-Path $Data 'daten' 'logs') -Filter 'app-*.log' | Select-String -SimpleMatch 'startup.dataNewer') }

$version = StoredVersion
"stored before: version $version"
# the version follows the content (Dataset.java): 2 without a resting shift and without demand for the day after, 3 or 4 with them
if ($version -notin '2', '3', '4') { throw "the stored master data are in format $version, not in one this program knows" }
Sql "update dataset set doc = insert(doc, locate('version', doc) + 9, 1, '5')"
$version = StoredVersion
"stored now: version $version"
if ($version -ne '5') { throw "the stored master data are in format $version, not 5" }
$before = Dump 'before.sql'
$refusals = (Refusals).Count

$env:DISPOFOLD_SELFTEST_OPEN_EXISTING = $Earlier
try { $p = Start-Process -Wait -PassThru $Program -ArgumentList '--selftest', "$Out/result.json", '--data', $Data }
finally { Remove-Item Env:DISPOFOLD_SELFTEST_OPEN_EXISTING }

"exit code $($p.ExitCode)"
$result = Get-Content -Raw "$Out/result.json" -ErrorAction SilentlyContinue
"result: $result"
$log = Refusals | Select-Object -Skip $refusals
"refusals in the log of the app: $($log.Line)"
'last lines of the logs:'
Get-ChildItem (Join-Path $Data 'daten' 'logs') -Filter 'app-*.log' | ForEach-Object { "--- $($_.Name)"; Get-Content $_.FullName -Tail 40 }
$after = Dump 'after.sql'
"database before $before, after $after; stored: version $(StoredVersion)"

$steps = ($result ? ($result | ConvertFrom-Json) : $null).steps
$detail = ($steps | Where-Object name -eq 'launcher').detail
$fails = @()
if ($p.ExitCode -ne 1) { $fails += "exit code $($p.ExitCode), not 1" }
if ($detail -notmatch '^desktop\.version\.formatNewer: ' -or $detail -notmatch 'Stammdaten im Format 5 \(bekannt bis \d+\)') { $fails += "the result does not name the reason: [$detail]" }
if ($steps.name -contains 'backend verified') { $fails += 'the app came up on the data' }
if (-not ($log.Line -match 'the stored master data have version 5 ')) { $fails += 'no startup.dataNewer with version 5 in the log of the app' }
if ($after -ne $before) { $fails += 'the database has changed' }
if ($fails) { throw "newer data: $($fails -join '; ')" }
'newer data refused, the database as it was'
