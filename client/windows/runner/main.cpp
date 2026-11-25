#include <flutter/dart_project.h>
#include <flutter/flutter_view_controller.h>
#include <windows.h>

#include <filesystem>

#include "flutter_window.h"
#include "utils.h"

namespace {

// 运行数据、日志和临时文件都放在程序目录下的 nexus-data，避免 Flutter 与
// libmpv 往 C 盘用户临时目录写文件。已设置 NEXUS_DATA_DIR 时沿用调用方目录。
void ConfigureRuntimeDirectories() {
  wchar_t exe_path[MAX_PATH] = {0};
  if (::GetModuleFileNameW(nullptr, exe_path, MAX_PATH) == 0) {
    return;
  }

  constexpr DWORD kBufferLength = MAX_PATH * 4;
  wchar_t configured[kBufferLength] = {0};
  const DWORD configured_length = ::GetEnvironmentVariableW(
      L"NEXUS_DATA_DIR", configured, kBufferLength);

  std::filesystem::path data_dir;
  if (configured_length > 0 && configured_length < kBufferLength) {
    data_dir = std::filesystem::path(configured);
  } else {
    data_dir = std::filesystem::path(exe_path).parent_path() / L"nexus-data";
    ::SetEnvironmentVariableW(L"NEXUS_DATA_DIR", data_dir.c_str());
  }

  const std::filesystem::path temp_dir = data_dir / L"tmp";
  std::error_code error;
  std::filesystem::create_directories(temp_dir, error);
  if (!error) {
    ::SetEnvironmentVariableW(L"TEMP", temp_dir.c_str());
    ::SetEnvironmentVariableW(L"TMP", temp_dir.c_str());
  }
}

}  // namespace

int APIENTRY wWinMain(_In_ HINSTANCE instance, _In_opt_ HINSTANCE prev,
                      _In_ wchar_t *command_line, _In_ int show_command) {
  // 必须早于 Flutter 引擎和 libmpv 启动，否则临时文件已经写到 C 盘。
  ConfigureRuntimeDirectories();

  // Attach to console when present (e.g., 'flutter run') or create a
  // new console when running with a debugger.
  if (!::AttachConsole(ATTACH_PARENT_PROCESS) && ::IsDebuggerPresent()) {
    CreateAndAttachConsole();
  }

  // Initialize COM, so that it is available for use in the library and/or
  // plugins.
  ::CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);

  flutter::DartProject project(L"data");

  std::vector<std::string> command_line_arguments =
      GetCommandLineArguments();

  project.set_dart_entrypoint_arguments(std::move(command_line_arguments));

  FlutterWindow window(project);
  Win32Window::Point origin(10, 10);
  Win32Window::Size size(1440, 900);
  if (!window.Create(L"NexusSearch", origin, size)) {
    return EXIT_FAILURE;
  }
  window.SetQuitOnClose(true);

  ::MSG msg;
  while (::GetMessage(&msg, nullptr, 0, 0)) {
    ::TranslateMessage(&msg);
    ::DispatchMessage(&msg);
  }

  ::CoUninitialize();
  return EXIT_SUCCESS;
}
