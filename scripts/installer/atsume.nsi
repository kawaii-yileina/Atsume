; Atsume Windows 安装包脚本。
;
; 只负责把已经准备好的发布目录打包成安装器，不做构建。
; 发布目录必须包含客户端、backend\atsume.jar、runtime 和 libmpv-2.dll。
; 默认安装到用户级程序目录（%LOCALAPPDATA%\Programs\Atsume），
; 不需要管理员权限；运行数据在 %APPDATA%\Atsume，与安装目录分离，
; 所以安装向导里可以改成任意可写目录，覆盖安装也不会丢数据。

Unicode true
!ifdef FAST_TEST
  SetCompressor zlib
!else
  SetCompressor /SOLID lzma
  SetCompressorDictSize 16
!endif
SetDatablockOptimize on
CRCCheck on

!include "MUI2.nsh"

!ifndef STAGE_DIR
  !error "缺少 STAGE_DIR，请通过 /DSTAGE_DIR=发布目录 传入"
!endif
!ifndef OUTFILE
  !error "缺少 OUTFILE，请通过 /DOUTFILE=安装包路径 传入"
!endif
!ifndef APP_VERSION
  !define APP_VERSION "0.1.0-alpha"
!endif
!ifndef APP_FILE_VERSION
  !define APP_FILE_VERSION "0.1.0.0"
!endif
!ifndef APP_ICON
  !define APP_ICON "client\windows\runner\resources\app_icon.ico"
!endif

Name "Atsume"
OutFile "${OUTFILE}"
InstallDir "$LOCALAPPDATA\Programs\Atsume"
InstallDirRegKey HKCU "Software\Atsume" "InstallDir"
RequestExecutionLevel user
BrandingText "Atsume ${APP_VERSION}"

VIProductVersion "${APP_FILE_VERSION}"
VIAddVersionKey /LANG=2052 "ProductName" "Atsume"
VIAddVersionKey /LANG=2052 "CompanyName" "Atsume"
VIAddVersionKey /LANG=2052 "FileDescription" "Atsume 安装程序"
VIAddVersionKey /LANG=2052 "FileVersion" "${APP_VERSION}"
VIAddVersionKey /LANG=2052 "LegalCopyright" "Atsume contributors"

!define MUI_ABORTWARNING
!define MUI_ICON "${APP_ICON}"
!define MUI_UNICON "${APP_ICON}"
!define MUI_FINISHPAGE_NOAUTOCLOSE

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "SimpChinese"

; 覆盖安装前确认程序没在运行：否则文件被占用时安装仍会“成功”，
; 用户看到的还是旧版本。窗口标题由 Flutter 设成 Atsume。
; 静默安装（/S）不能弹 MessageBox，否则批量部署会一直挂起；
; 用退出码 2 表示“程序正在运行”。
Function .onInit
  FindWindow $0 "" "Atsume"
  StrCmp $0 0 done
  IfSilent silentRunning
  MessageBox MB_OK|MB_ICONSTOP "Atsume 正在运行，请先关闭程序再安装。"
  Abort
  silentRunning:
    SetErrorLevel 2
    Abort
  done:
FunctionEnd

Function un.onInit
  FindWindow $0 "" "Atsume"
  StrCmp $0 0 done
  IfSilent silentRunning
  MessageBox MB_OK|MB_ICONSTOP "Atsume 正在运行，请先关闭程序再卸载。"
  Abort
  silentRunning:
    SetErrorLevel 2
    Abort
  done:
FunctionEnd

Section "Atsume" SecMain
  SetOutPath "$INSTDIR"
  File /r "${STAGE_DIR}\*.*"

  WriteUninstaller "$INSTDIR\uninstall.exe"

!ifdef TEST_MODE
  ; 测试安装不创建快捷方式和卸载项，但仍要写入安装目录，
  ; 否则卸载器启动时找不到 $INSTDIR，会直接退出。
  WriteRegStr HKCU "Software\Atsume" "InstallDir" "$INSTDIR"
!endif
!ifndef TEST_MODE
  CreateDirectory "$SMPROGRAMS\Atsume"
  CreateShortCut "$SMPROGRAMS\Atsume\Atsume.lnk" "$INSTDIR\atsume.exe" "" "$INSTDIR\atsume.exe" 0
  CreateShortCut "$DESKTOP\Atsume.lnk" "$INSTDIR\atsume.exe" "" "$INSTDIR\atsume.exe" 0

  WriteRegStr HKCU "Software\Atsume" "InstallDir" "$INSTDIR"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\Atsume" "DisplayName" "Atsume"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\Atsume" "DisplayVersion" "${APP_VERSION}"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\Atsume" "DisplayIcon" "$INSTDIR\atsume.exe"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\Atsume" "UninstallString" '"$INSTDIR\uninstall.exe"'
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\Atsume" "NoModify" 1
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\Atsume" "NoRepair" 1
!endif
SectionEnd

Section "Uninstall"
!ifdef TEST_MODE
  FileOpen $9 "$INSTDIR\uninstall-debug.log" w
  FileWrite $9 "uninstall start$\r$\n"
  FileClose $9
!endif
!ifndef TEST_MODE
  Delete "$SMPROGRAMS\Atsume\Atsume.lnk"
  RMDir "$SMPROGRAMS\Atsume"
  Delete "$DESKTOP\Atsume.lnk"
!endif

  ; 程序文件按安装清单删除；用户自己放进安装目录的文件不会被通配符误删。
  ; 用户数据在 %APPDATA%\Atsume，下面单独询问。
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\backend"
  RMDir /r "$INSTDIR\data"
  Delete "$INSTDIR\atsume.exe"
  Delete "$INSTDIR\uninstall.exe"
  Delete "$INSTDIR\cnativeapi.dll"
  Delete "$INSTDIR\d3dcompiler_47.dll"
  Delete "$INSTDIR\file_selector_windows_plugin.dll"
  Delete "$INSTDIR\flutter_windows.dll"
  Delete "$INSTDIR\libEGL.dll"
  Delete "$INSTDIR\libGLESv2.dll"
  Delete "$INSTDIR\libmpv-2.dll"
  Delete "$INSTDIR\media_kit_libs_windows_video_plugin.dll"
  Delete "$INSTDIR\media_kit_video_plugin.dll"
  Delete "$INSTDIR\vk_swiftshader.dll"
  Delete "$INSTDIR\vulkan-1.dll"
  Delete "$INSTDIR\WebView2Loader.dll"
  Delete "$INSTDIR\webview_windows_plugin.dll"
  Delete "$INSTDIR\zlib.dll"
  Delete "$INSTDIR\LICENSE"
  Delete "$INSTDIR\README.md"
  Delete "$INSTDIR\SECURITY.md"
  Delete "$INSTDIR\CONTRIBUTING.md"
  Delete "$INSTDIR\THIRD_PARTY_NOTICES.md"

!ifdef TEST_MODE
  RMDir /r "$INSTDIR"
  Goto UninstallDone
!endif

  ; /S 静默卸载不能弹框：默认保留用户数据，避免自动化卸载误删账号与观看记录。
  IfSilent KeepData
  MessageBox MB_YESNO|MB_ICONQUESTION "是否同时删除本地数据？$\r$\n$\r$\n数据目录：$APPDATA\Atsume$\r$\n包含收藏、观看记录、设置、LLM 配置和浏览器登录状态。选择「否」会保留这些数据，方便以后重装继续使用。" IDYES RemoveData IDNO KeepData

  RemoveData:
    ; %APPDATA% 不可写时程序会回退到安装目录下的 atsuma-data，
    ; 这里也必须跟随“是否删除数据”的选择，不能在询问前就删掉。
    RMDir /r "$INSTDIR\atsume-data"
    RMDir /r "$APPDATA\Atsume"
    Goto CleanDir

  KeepData:
    DetailPrint "已保留 $APPDATA\Atsume"

  CleanDir:
    RMDir "$INSTDIR"

!ifdef TEST_MODE
  UninstallDone:
!endif
  DeleteRegKey HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\Atsume"
  DeleteRegKey HKCU "Software\Atsume"
SectionEnd
