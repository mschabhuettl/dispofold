; Hooks into the NSIS setup of the bundler (bundle.windows.nsis.installerHooks in tauri.conf.json).

!macro NSIS_HOOK_PREINSTALL
  ; An update over an older setup: the program files of the previous version (app\ and runtime\) are moved aside
  ; and removed after the copy, so that none of them stays (the old backend jar, for example); the setup only copies
  ; over them. Runs before the bundler's check for a running program: while the program runs, it keeps files in both
  ; folders open, the rename fails and the setup goes on as before. Data (daten\) and the program's own updates
  ; (versionen\) are not touched.
  IfFileExists "$INSTDIR\app\bundle.json" 0 +4
    RMDir /r "$INSTDIR\app.previous"
    ClearErrors
    Rename "$INSTDIR\app" "$INSTDIR\app.previous"
  IfFileExists "$INSTDIR\runtime\release" 0 +4
    RMDir /r "$INSTDIR\runtime.previous"
    ClearErrors
    Rename "$INSTDIR\runtime" "$INSTDIR\runtime.previous"
  ClearErrors
!macroend

!macro NSIS_HOOK_POSTINSTALL
  RMDir /r "$INSTDIR\app.previous"
  RMDir /r "$INSTDIR\runtime.previous"
  ; The silent uninstall command: winget and software distribution tools run it to uninstall without a dialog.
  ; The bundler writes only UninstallString, which opens the uninstaller's window.
  WriteRegStr SHCTX "${UNINSTKEY}" "QuietUninstallString" "$\"$INSTDIR\uninstall.exe$\" /S"
!macroend

!macro NSIS_HOOK_POSTUNINSTALL
  ; The marker of a package manager that installed this setup (Chocolatey writes it next to runtime\, docs/desktop.md):
  ; left behind, it would also leave the updates of a later setup without a package manager to one. A silent update
  ; (/S, as Chocolatey runs the setup) does not uninstall first, so it keeps the marker. Then the folder goes too if
  ; nothing else is left.
  Delete "$INSTDIR\PACKAGE_MANAGER"
  RMDir "$INSTDIR"
!macroend

; The setup stops (Abort) when WebView2 is missing and its bootstrapper cannot install it: no connection, or a policy
; that forbids it. Silent (/S, as package managers run the setup) the bundler then ends without a word. Here a line on
; the console of the caller (or its redirected output) and in Dispofold-setup.log in the temporary folder, and exit
; code 3.
Function .onInstFailed
  ReadRegStr $0 HKLM "SOFTWARE\WOW6432Node\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}" "pv"
  ${If} $0 == ""
    ReadRegStr $0 HKLM "SOFTWARE\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}" "pv"
  ${EndIf}
  ${If} $0 == ""
    ReadRegStr $0 HKCU "SOFTWARE\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}" "pv"
  ${EndIf}
  ${If} $0 == ""
    StrCpy $2 "Dispofold-Setup abgebrochen: Die Microsoft Edge WebView2 Runtime fehlt und konnte nicht installiert werden (keine Internetverbindung oder eine Richtlinie verbietet es). Bitte WebView2 installieren und das Setup erneut starten."
    FileOpen $1 "$TEMP\Dispofold-setup.log" a
    FileSeek $1 0 END
    FileWrite $1 "$2$\r$\n"
    FileClose $1
    System::Call 'kernel32::AttachConsole(i -1)'
    System::Call 'kernel32::GetStdHandle(i -11)i.r0'
    ${If} $0 <> 0
    ${AndIf} $0 <> -1
      FileWrite $0 "$2$\r$\n"
    ${EndIf}
    SetErrorLevel 3
  ${EndIf}
FunctionEnd
