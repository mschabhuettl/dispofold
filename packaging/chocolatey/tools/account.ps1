# Which account the per-user setup lands in (chocolateyInstall.ps1): Chocolatey mostly runs elevated, and with a
# separate administrator account (elevation with other credentials) the program, its uninstall entry (HKCU) and its
# Start menu entry go to that account's profile, not to the one signed in at the screen.

# The warning to give, or $null: only when elevated and the account signed in to this session (the owner of its
# explorer.exe) is another one than the account running the install.
function Get-OtherAccountWarning([bool] $Elevated, [string] $SignedIn, [string] $Running) {
  if (-not $Elevated -or -not $SignedIn -or -not $Running -or $SignedIn -eq $Running) { return $null }
  return "Dispofold is installed for the account that runs Chocolatey: $Running. Signed in to this session is $SignedIn. " +
    "The program, its Start menu entry and its uninstall entry are in the profile of $Running; $SignedIn does not see them. " +
    "To use Dispofold as $SignedIn, uninstall it here and install it while running as $SignedIn."
}

# The account signed in to the session of this process (owner of its explorer.exe), or $null (a service, a CI runner).
function Get-SignedInAccount {
  $session = (Get-Process -Id $PID).SessionId
  $shell = Get-CimInstance Win32_Process -Filter "Name = 'explorer.exe' AND SessionId = $session" -ErrorAction SilentlyContinue |
    Select-Object -First 1
  if (-not $shell) { return $null }
  $owner = Invoke-CimMethod -InputObject $shell -MethodName GetOwner -ErrorAction SilentlyContinue
  if (-not $owner -or -not $owner.User) { return $null }
  return "$($owner.Domain)\$($owner.User)"
}

# The warning for this install, or $null; a failing look never stops the install.
function Get-InstallAccountWarning {
  try {
    $me = [Security.Principal.WindowsIdentity]::GetCurrent()
    $elevated = ([Security.Principal.WindowsPrincipal] $me).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
    return Get-OtherAccountWarning $elevated (Get-SignedInAccount) $me.Name
  } catch {
    return $null
  }
}
