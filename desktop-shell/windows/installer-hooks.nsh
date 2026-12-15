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
