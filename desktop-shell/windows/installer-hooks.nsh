; Hooks into the NSIS setup of the bundler (bundle.windows.nsis.installerHooks in tauri.conf.json).

!macro NSIS_HOOK_POSTINSTALL
  ; The silent uninstall command: winget and software distribution tools run it to uninstall without a dialog.
  ; The bundler writes only UninstallString, which opens the uninstaller's window.
  WriteRegStr SHCTX "${UNINSTKEY}" "QuietUninstallString" "$\"$INSTDIR\uninstall.exe$\" /S"
!macroend
