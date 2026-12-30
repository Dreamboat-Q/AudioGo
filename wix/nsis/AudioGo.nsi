Unicode true
RequestExecutionLevel admin
!include "MUI2.nsh"
!include "LogicLib.nsh"
Name "AudioGo"
OutFile "AudioGo-Setup.exe"
Icon "gemacast-mobile\src-tauri\icons\icon.ico"
UninstallIcon "gemacast-mobile\src-tauri\icons\icon.ico"
InstallDir "$PROGRAMFILES64\Audio-Go"
InstallDirRegKey HKLM "Software\Audio-Go" "InstallDir"
!define APP_EXE "Audio-Go.exe"
!define MUI_ABORTWARNING
!define MUI_WELCOMEPAGE_TITLE "欢迎安装 AudioGo"
!define MUI_WELCOMEPAGE_TEXT "AudioGo 可通过 Wi-Fi / 局域网将 Windows 电脑音频低延迟传输到 Android 设备。$\r$\n$\r$\n安装程序将创建必要的局域网防火墙规则。"
!define MUI_FINISHPAGE_TITLE "AudioGo 安装完成"
!define MUI_FINISHPAGE_TEXT "AudioGo 已安装到电脑。程序启动后会驻留在右下角托盘，右键托盘图标即可开始/停止传输、查看已连接设备。"
!define MUI_FINISHPAGE_RUN "$INSTDIR\Audio-Go.exe"
!define MUI_FINISHPAGE_RUN_TEXT "立即启动 AudioGo"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "SimpChinese"
Section "AudioGo" SEC_MAIN
  SectionIn RO
  ; AudioGo is installed for the signed-in user; keep the Start Menu shortcut in
  ; that user's Programs folder so an existing Start pin keeps pointing at it.
  SetShellVarContext current
  FileOpen $9 "$TEMP\Audio-Go-Setup-Diagnostic.log" w
  FileWrite $9 "NSIS started. WINDIR=$WINDIR SYSDIR=$SYSDIR INSTDIR=$INSTDIR SMPROGRAMS=$SMPROGRAMS$\r$\n"
  FileClose $9
  ; A running Audio-Go.exe locks the binary: `File` below cannot overwrite it and
  ; in silent mode the install would finish "successfully" while keeping the old
  ; exe. Stop any running instance first so the payload is actually replaced.
  ExecWait '"$WINDIR\Sysnative\taskkill.exe" /IM Audio-Go.exe /T /F' $0
  ; Give Windows a moment to release the executable file lock before overwriting.
  Sleep 1000
  ExecWait '"$WINDIR\Sysnative\taskkill.exe" /IM Audio-Go.exe /T /F' $0
  FileOpen $9 "$TEMP\Audio-Go-Setup-Diagnostic.log" a
  FileWrite $9 "Stopped running instance (taskkill exit code: $0)$\r$\n"
  FileClose $9
  SetOutPath "$INSTDIR"
  File "wix\nsis\staging\Audio-Go.exe"
  File ".github\scripts\manage-firewall.ps1"
  File ".github\scripts\remove-legacy-msi.ps1"
  ExecWait '"$WINDIR\Sysnative\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "$INSTDIR\manage-firewall.ps1" -Action Add -ProgramPath "$INSTDIR\Audio-Go.exe"' $0
  FileOpen $9 "$TEMP\Audio-Go-Setup-Diagnostic.log" a
  FileWrite $9 "Firewall configuration exit code: $0$\r$\n"
  FileClose $9
  ${If} $0 != 0
    ExecWait '"$WINDIR\Sysnative\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "$INSTDIR\manage-firewall.ps1" -Action Remove -ProgramPath "$INSTDIR\Audio-Go.exe"' $1
    Delete "$INSTDIR\manage-firewall.ps1"
    Delete "$INSTDIR\Audio-Go.exe"
    RMDir "$INSTDIR"
    IfSilent firewall_setup_failed
    MessageBox MB_ICONSTOP "无法配置 AudioGo 局域网防火墙规则。安装已中止，请检查 Windows 防火墙服务或安全软件后重试。"
    firewall_setup_failed:
    Abort
  ${EndIf}
  ExecWait '"$WINDIR\Sysnative\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "$INSTDIR\remove-legacy-msi.ps1"' $0
  FileOpen $9 "$TEMP\Audio-Go-Setup-Diagnostic.log" a
  FileWrite $9 "Legacy MSI cleanup exit code: $0$\r$\n"
  FileClose $9
  ${If} $0 != 0
    ExecWait '"$WINDIR\Sysnative\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "$INSTDIR\manage-firewall.ps1" -Action Remove -ProgramPath "$INSTDIR\Audio-Go.exe"' $1
    Delete "$INSTDIR\remove-legacy-msi.ps1"
    Delete "$INSTDIR\manage-firewall.ps1"
    Delete "$INSTDIR\Audio-Go.exe"
    RMDir "$INSTDIR"
    DetailPrint "Legacy MSI cleanup failed (PowerShell exit code: $0)"
    IfSilent legacy_msi_failed
    MessageBox MB_ICONSTOP "无法自动卸载旧版安装程序。请先在 Windows“已安装的应用”中卸载旧版本，再重新运行此安装程序。"
    legacy_msi_failed:
    Abort
  ${EndIf}
  Delete "$INSTDIR\remove-legacy-msi.ps1"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateDirectory "$SMPROGRAMS\AudioGo"
  ; Windows Start pins are keyed to the shortcut identity. Do not overwrite an
  ; existing AudioGo.lnk on upgrade (same fixed InstallDir), otherwise the Start
  ; tile can disappear after an in-place install.
  IfFileExists "$SMPROGRAMS\AudioGo\AudioGo.lnk" audio_go_shortcut_ready
    CreateShortcut "$SMPROGRAMS\AudioGo\AudioGo.lnk" "$INSTDIR\Audio-Go.exe" "" "$INSTDIR\Audio-Go.exe" 0
  audio_go_shortcut_ready:
  FileOpen $9 "$TEMP\Audio-Go-Setup-Diagnostic.log" a
  FileWrite $9 "Start menu shortcut ready: $SMPROGRAMS\AudioGo\AudioGo.lnk$\r$\n"
  FileClose $9
  ; Desktop is intentionally left clean (shortcut is available from Start Menu).
  ; Windows keeps a per-user icon cache: without this the desktop shortcut can keep
  ; showing the old low-res icon even after the exe was replaced.
  System::Call 'shell32::SHChangeNotify(i 0x08000000, i 0, i 0, i 0)'
  ExecWait '"$WINDIR\System32\ie4uinit.exe" -show' $0
  ; Remove the pre-1.2 shortcut names so the old "Audio-Go" label does not linger.
  Delete "$SMPROGRAMS\Audio-Go\Audio-Go.lnk"
  RMDir "$SMPROGRAMS\Audio-Go"
  Delete "$DESKTOP\Audio-Go.lnk"
  WriteRegStr HKLM "Software\Audio-Go" "InstallDir" "$INSTDIR"
  ; AudioGo defaults to launch-on-startup. Always register the current install path here:
  ; the old condition only looked for the pre-rename "Gemacast" value, so a clean
  ; install/upgrade left AudioGo missing from Run and the PC stayed silent after reboot.
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "Audio-Go" '"$INSTDIR\Audio-Go.exe"'
  DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "Gemacast"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Audio-Go" "DisplayName" "AudioGo"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Audio-Go" "DisplayVersion" "4.6.2"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Audio-Go" "Publisher" "AudioGo Project"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Audio-Go" "DisplayIcon" "$INSTDIR\Audio-Go.exe"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Audio-Go" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegDWORD HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Audio-Go" "NoModify" 1
  WriteRegDWORD HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Audio-Go" "NoRepair" 1
  ExecWait '"$WINDIR\Sysnative\netsh.exe" int ipv4 add excludedportrange protocol=tcp startport=23555 numberofports=5 store=persistent' $0
  FileOpen $9 "$TEMP\Audio-Go-Setup-Diagnostic.log" a
  FileWrite $9 "TCP port reservation exit code: $0$\r$\n"
  FileClose $9
  ExecWait '"$WINDIR\Sysnative\netsh.exe" int ipv4 add excludedportrange protocol=udp startport=23555 numberofports=5 store=persistent' $0
  FileOpen $9 "$TEMP\Audio-Go-Setup-Diagnostic.log" a
  FileWrite $9 "UDP port reservation exit code: $0$\r$\n"
  FileClose $9
SectionEnd
Section "Uninstall"
  SetShellVarContext current
  ExecWait '"$WINDIR\Sysnative\taskkill.exe" /IM Audio-Go.exe /T /F' $0
  ExecWait '"$WINDIR\Sysnative\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "$INSTDIR\manage-firewall.ps1" -Action Remove -ProgramPath "$INSTDIR\Audio-Go.exe"' $0
  FileOpen $9 "$TEMP\Audio-Go-Setup-Diagnostic.log" a
  FileWrite $9 "Firewall removal exit code: $0$\r$\n"
  FileClose $9
  ${If} $0 != 0
    IfSilent firewall_remove_failed
    MessageBox MB_ICONSTOP "无法移除 AudioGo 的局域网防火墙规则。卸载已中止，请检查 Windows 防火墙服务后重试。"
    firewall_remove_failed:
    Abort
  ${EndIf}
  ExecWait '"$WINDIR\Sysnative\netsh.exe" int ipv4 delete excludedportrange protocol=tcp startport=23555 numberofports=5 store=persistent' $0
  ExecWait '"$WINDIR\Sysnative\netsh.exe" int ipv4 delete excludedportrange protocol=udp startport=23555 numberofports=5 store=persistent' $0
  Delete "$DESKTOP\AudioGo.lnk"
  Delete "$DESKTOP\Audio-Go.lnk"
  Delete "$SMPROGRAMS\AudioGo\AudioGo.lnk"
  RMDir "$SMPROGRAMS\AudioGo"
  Delete "$SMPROGRAMS\Audio-Go\Audio-Go.lnk"
  RMDir "$SMPROGRAMS\Audio-Go"
  Delete "$INSTDIR\remove-legacy-msi.ps1"
  Delete "$INSTDIR\manage-firewall.ps1"
  Delete "$INSTDIR\Audio-Go.exe"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  DeleteRegKey HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\Audio-Go"
  DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "Audio-Go"
  DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "Gemacast"
  DeleteRegKey HKLM "Software\Audio-Go"
SectionEnd
