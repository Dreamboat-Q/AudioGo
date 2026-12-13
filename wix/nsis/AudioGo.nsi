Unicode true
RequestExecutionLevel admin
!include "MUI2.nsh"
Name "Audio-Go"
OutFile "Audio-Go-Setup.exe"
InstallDir "$PROGRAMFILES64\Audio-Go"
InstallDirRegKey HKLM "Software\Audio-Go" "InstallDir"
!define UNINST_KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\Audio-Go"
!define APP_EXE "Audio-Go.exe"
!define MUI_ABORTWARNING
!define MUI_WELCOMEPAGE_TITLE "欢迎安装 Audio-Go"
!define MUI_WELCOMEPAGE_TEXT "Audio-Go 可通过 Wi-Fi / 局域网将 Windows 电脑音频低延迟传输到 Android 设备。$\r$\n$\r$\n安装程序将创建必要的局域网防火墙规则。"
!define MUI_FINISHPAGE_TITLE "Audio-Go 安装完成"
!define MUI_FINISHPAGE_TEXT "Audio-Go 已安装到电脑。"
!define MUI_FINISHPAGE_RUN "$INSTDIR\${APP_EXE}"
!define MUI_FINISHPAGE_RUN_TEXT "立即启动 Audio-Go"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "SimpChinese"
!insertmacro MUI_LANGUAGE "English"
Function .onInit
  !insertmacro MUI_LANGDLL_DISPLAY
FunctionEnd
Section "Audio-Go" SEC_MAIN
  SectionIn RO
  SetOutPath "$INSTDIR"
  File "wix\nsis\staging\Audio-Go.exe"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateDirectory "$SMPROGRAMS\Audio-Go"
  CreateShortcut "$SMPROGRAMS\Audio-Go\Audio-Go.lnk" "$INSTDIR\${APP_EXE}"
  CreateShortcut "$DESKTOP\Audio-Go.lnk" "$INSTDIR\${APP_EXE}"
  WriteRegStr HKLM "Software\Audio-Go" "InstallDir" "$INSTDIR"
  WriteRegStr HKLM "\${UNINST_KEY}" "DisplayName" "Audio-Go"
  WriteRegStr HKLM "\${UNINST_KEY}" "DisplayVersion" "1.1.0"
  WriteRegStr HKLM "\${UNINST_KEY}" "Publisher" "Audio-Go Project"
  WriteRegStr HKLM "\${UNINST_KEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegDWORD HKLM "\${UNINST_KEY}" "NoModify" 1
  WriteRegDWORD HKLM "\${UNINST_KEY}" "NoRepair" 1
  ExecWait 'netsh advfirewall firewall add rule name="Audio-Go (TCP)" dir=in action=allow program="$INSTDIR\${APP_EXE}" protocol=TCP remoteip=localsubnet profile=any' $0
  ExecWait 'netsh advfirewall firewall add rule name="Audio-Go (UDP)" dir=in action=allow program="$INSTDIR\${APP_EXE}" protocol=UDP remoteip=localsubnet profile=any' $0
SectionEnd
Section "Uninstall"
  ExecWait 'taskkill /IM \${APP_EXE} /T /F' $0
  ExecWait 'netsh advfirewall firewall delete rule name="Audio-Go (TCP)" program="$INSTDIR\${APP_EXE}"' $0
  ExecWait 'netsh advfirewall firewall delete rule name="Audio-Go (UDP)" program="$INSTDIR\${APP_EXE}"' $0
  Delete "$DESKTOP\Audio-Go.lnk"
  Delete "$SMPROGRAMS\Audio-Go\Audio-Go.lnk"
  RMDir "$SMPROGRAMS\Audio-Go"
  Delete "$INSTDIR\${APP_EXE}"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  DeleteRegKey HKLM "\${UNINST_KEY}"
  DeleteRegKey HKLM "Software\Audio-Go"
SectionEnd
