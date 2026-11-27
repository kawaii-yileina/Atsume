#include <flutter/dart_project.h>
#include <flutter/flutter_view_controller.h>
#include <windows.h>

#include <filesystem>
#include <fstream>
#include <string>
#include <vector>

#include "flutter_window.h"
#include "utils.h"

namespace {

constexpr DWORD kEnvironmentBufferLength = 32767;

// 读取环境变量；不存在或超出缓冲上限时返回空串。
std::wstring ReadEnvironment(const wchar_t* name) {
  std::wstring buffer(kEnvironmentBufferLength, L'\0');
  const DWORD length =
      ::GetEnvironmentVariableW(name, buffer.data(), kEnvironmentBufferLength);
  if (length == 0 || length >= kEnvironmentBufferLength) {
    return std::wstring();
  }
  buffer.resize(length);
  return buffer;
}

// 候选数据目录，按优先级排列：
//   1. 调用方显式设置的 ATSUME_DATA_DIR（开发调试、自动化测试）；
//   2. %APPDATA%\Atsume，和常见 Windows 应用一致，
//      覆盖安装、换安装位置都不会丢收藏和设置；
//   3. 程序目录下的 atsume-data，只在用户目录不可写时兜底，
//      例如从被安全软件限制的目录启动时仍能运行。
std::vector<std::filesystem::path> CandidateDataDirectories(
    const std::filesystem::path& executable_dir) {
  std::vector<std::filesystem::path> candidates;

  const std::wstring configured = ReadEnvironment(L"ATSUME_DATA_DIR");
  if (!configured.empty()) {
    // 显式配置只尝试一次：用户指定了目录就不该被静默改到别处。
    candidates.emplace_back(configured);
    return candidates;
  }

  const std::wstring roaming_app_data = ReadEnvironment(L"APPDATA");
  if (!roaming_app_data.empty()) {
    candidates.emplace_back(
        std::filesystem::path(roaming_app_data) / L"Atsume");
  }
  candidates.push_back(executable_dir / L"atsume-data");
  return candidates;
}

// 真正验证可写：只创建目录不够，低完整性进程、只读目录、磁盘满
// 都可能让后续写日志和数据库时直接失败，那时 Flutter 已经来不及报错。
bool EnsureDirectoryWritable(const std::filesystem::path& directory) {
  std::error_code error;
  std::filesystem::create_directories(directory, error);
  if (error) {
    return false;
  }

  const std::filesystem::path probe = directory / L".write-probe";
  {
    std::ofstream file(probe, std::ios::binary | std::ios::trunc);
    if (!file) {
      return false;
    }
  }
  std::filesystem::remove(probe, error);
  return true;
}

void ShowStartupError(const std::wstring& message) {
  ::MessageBoxW(nullptr, message.c_str(), L"Atsume 无法启动",
                MB_OK | MB_ICONERROR);
}

// 保证后端 Java 进程和 WebView2 子进程跟随主程序一起结束。
//
// Windows 不会因为父进程退出就终止子进程：之前 File 管理器强杀 atsume.exe 后，
// javaw.exe 会一直持有数据库和端口。把当前进程加入带 KILL_ON_JOB_CLOSE 的
// Job Object 之后，主进程无论正常退出、崩溃还是被强杀，内核都会终止整组进程。
// 句柄故意保持打开；一旦关闭就会立刻触发终止，所以不能放进局部作用域释放。
HANDLE g_process_job = nullptr;

void EnsureChildrenDieWithApp() {
  HANDLE job = ::CreateJobObjectW(nullptr, nullptr);
  if (job == nullptr) {
    return;
  }
  JOBOBJECT_EXTENDED_LIMIT_INFORMATION limits = {};
  limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
  if (!::SetInformationJobObject(job, JobObjectExtendedLimitInformation,
                                 &limits, sizeof(limits))) {
    ::CloseHandle(job);
    return;
  }
  // 进程已经在不允许嵌套的 Job 里时赋值会失败；这时仍然依赖正常关闭流程，
  // 但不能因此阻止应用启动。
  if (!::AssignProcessToJobObject(job, ::GetCurrentProcess())) {
    ::CloseHandle(job);
    return;
  }
  g_process_job = job;
}

// 必须早于 Flutter 引擎和 libmpv 启动：两者都会读取 TEMP/TMP 落地临时文件。
// 返回 false 表示没有任何可用数据目录，调用方应直接退出。
bool ConfigureRuntimeDirectories() {
  wchar_t executable_path[MAX_PATH] = {0};
  if (::GetModuleFileNameW(nullptr, executable_path, MAX_PATH) == 0) {
    ShowStartupError(L"无法获取程序所在路径（GetModuleFileName 失败）。");
    return false;
  }
  const std::filesystem::path executable_dir =
      std::filesystem::path(executable_path).parent_path();

  std::filesystem::path data_dir;
  bool resolved = false;
  for (const auto& candidate : CandidateDataDirectories(executable_dir)) {
    if (EnsureDirectoryWritable(candidate) &&
        EnsureDirectoryWritable(candidate / L"tmp")) {
      data_dir = candidate;
      resolved = true;
      break;
    }
  }

  if (!resolved) {
    ShowStartupError(
        L"无法创建可写的数据目录，程序无法启动。\r\n\r\n"
        L"已尝试：\r\n"
        L"  %APPDATA%\\Atsume\r\n"
        L"  程序目录下的 atsume-data\r\n\r\n"
        L"请检查目录权限、磁盘空间，或安全软件是否限制了本程序写入。");
    return false;
  }

  ::SetEnvironmentVariableW(L"ATSUME_DATA_DIR", data_dir.c_str());

  const std::filesystem::path temp_dir = data_dir / L"tmp";
  ::SetEnvironmentVariableW(L"TEMP", temp_dir.c_str());
  ::SetEnvironmentVariableW(L"TMP", temp_dir.c_str());
  return true;
}

}  // namespace

int APIENTRY wWinMain(_In_ HINSTANCE instance, _In_opt_ HINSTANCE prev,
                      _In_ wchar_t *command_line, _In_ int show_command) {
  // 必须早于 Flutter 引擎和 libmpv 启动，否则临时文件已经写到系统临时目录。
  if (!ConfigureRuntimeDirectories()) {
    return EXIT_FAILURE;
  }

  // 必须早于任何子进程创建：Java 后端、WebView2、Chrome 都在之后启动。
  EnsureChildrenDieWithApp();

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
  if (!window.Create(L"Atsume", origin, size)) {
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
