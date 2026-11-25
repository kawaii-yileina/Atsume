; NexusSearch Windows 安装包脚本。
;
; 只负责把已经准备好的发布目录打包成安装器，不做构建。
; 发布目录必须包含客户端、backend\nexus-search.jar、runtime 和 libmpv-2.dll。
; 默认安装到 D 盘，避免应用把 nexus-data 写到 Program Files 后没有写权限；
; 用户可以在安装向导里改成其它非系统盘目录。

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
!ifndef APP_ICON
  !define APP_ICON "client\windows\runner\resources\app_icon.ico"
!endif

Name "NexusSearch"
OutFile "${OUTFILE}"
InstallDir "D:\NexusSearch"
InstallDirRegKey HKCU "Software\NexusSearch" "InstallDir"
RequestExecutionLevel user
BrandingText "NexusSearch ${APP_VERSION}"

VIProductVersion "0.1.0.0"
VIAddVersionKey /LANG=2052 "ProductName" "NexusSearch"
VIAddVersionKey /LANG=2052 "CompanyName" "NexusSearch"
VIAddVersionKey /LANG=2052 "FileDescription" "NexusSearch 安装程序"
VIAddVersionKey /LANG=2052 "FileVersion" "${APP_VERSION}"
VIAddVersionKey /LANG=2052 "LegalCopyright" "NexusSearch contributors"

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

Section "NexusSearch" SecMain
  ; 安装到 Program Files 时，非管理员用户无法写 nexus-data。
  ; 这里提前拦住，避免安装成功但首次启动失败。
  StrCpy $0 "$INSTDIR" 3
  StrCmp $0 "C:\" 0 +3
    MessageBox MB_ICONSTOP "NexusSearch 会把运行数据放在安装目录的 nexus-data 中。$\r$\n请安装到非 C 盘的可写目录，例如 D:\NexusSearch。"
    Abort

  SetOutPath "$INSTDIR"
  File /r "${STAGE_DIR}\*.*"

  WriteUninstaller "$INSTDIR\uninstall.exe"

!ifdef TEST_MODE
  ; 测试安装不创建快捷方式和卸载项，但仍要写入安装目录，
  ; 否则卸载器启动时找不到 $INSTDIR，会直接退出。
  WriteRegStr HKCU "Software\NexusSearch" "InstallDir" "$INSTDIR"
!endif
!ifndef TEST_MODE
  CreateDirectory "$SMPROGRAMS\NexusSearch"
  CreateShortCut "$SMPROGRAMS\NexusSearch\NexusSearch.lnk" "$INSTDIR\nexus_desktop.exe" "" "$INSTDIR\nexus_desktop.exe" 0
  CreateShortCut "$DESKTOP\NexusSearch.lnk" "$INSTDIR\nexus_desktop.exe" "" "$INSTDIR\nexus_desktop.exe" 0

  WriteRegStr HKCU "Software\NexusSearch" "InstallDir" "$INSTDIR"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NexusSearch" "DisplayName" "NexusSearch"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NexusSearch" "DisplayVersion" "${APP_VERSION}"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NexusSearch" "DisplayIcon" "$INSTDIR\nexus_desktop.exe"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NexusSearch" "UninstallString" '"$INSTDIR\uninstall.exe"'
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NexusSearch" "NoModify" 1
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NexusSearch" "NoRepair" 1
!endif
SectionEnd

Section "Uninstall"
!ifdef TEST_MODE
  FileOpen $9 "$INSTDIR\uninstall-debug.log" w
  FileWrite $9 "uninstall start$\r$\n"
  FileClose $9
!endif
!ifndef TEST_MODE
  Delete "$SMPROGRAMS\NexusSearch\NexusSearch.lnk"
  RMDir "$SMPROGRAMS\NexusSearch"
  Delete "$DESKTOP\NexusSearch.lnk"
!endif

  ; 程序文件可以安全删除；nexus-data 是用户数据，单独询问。
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\backend"
  RMDir /r "$INSTDIR\data"
  Delete "$INSTDIR\*.dll"
  Delete "$INSTDIR\*.exe"
  Delete "$INSTDIR\*.json"
  Delete "$INSTDIR\*.txt"
  Delete "$INSTDIR\uninstall.exe"

!ifdef TEST_MODE
  RMDir /r "$INSTDIR"
  Goto UninstallDone
!endif

  MessageBox MB_YESNO|MB_ICONQUESTION "是否同时删除本地数据？$\r$\n$\r$\nnexus-data 里包含收藏、观看记录、设置、日志和浏览器配置。选择「否」会保留这个目录，方便以后重装继续使用。" IDYES RemoveData IDNO KeepData

  RemoveData:
    RMDir /r "$INSTDIR\nexus-data"
    Goto CleanDir

  KeepData:
    DetailPrint "已保留 $INSTDIR\nexus-data"

  CleanDir:
    RMDir "$INSTDIR"

!ifdef TEST_MODE
  UninstallDone:
!endif
  DeleteRegKey HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NexusSearch"
  DeleteRegKey HKCU "Software\NexusSearch"
SectionEnd
