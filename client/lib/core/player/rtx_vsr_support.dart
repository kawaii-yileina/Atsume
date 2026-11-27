import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../logging/app_logger.dart';

/// 判断当前机器是否具备 RTX VSR 的前提条件。
///
/// 这里只做“系统预检”：确认是 Windows 且显卡名带 RTX。
/// 驱动里有没有开启超分、mpv 能不能挂上 d3d11vpp，必须等首次实际选择时再验证，
/// 否则会把“有 RTX 显卡但驱动没开”误判成可用。
class RtxVsrSupport {
  static Future<bool>? _cached;

  static Future<bool> detect({bool refresh = false}) {
    if (refresh || _cached == null) {
      _cached = _probe();
    }
    return _cached!;
  }

  static Future<bool> _probe() async {
    if (!Platform.isWindows) {
      return false;
    }
    // 单元/组件测试环境里不启动真实的外部进程，避免留下未完成的计时器。
    if (Platform.environment.containsKey('FLUTTER_TEST')) {
      return false;
    }
    final executables = <String>[
      'nvidia-smi',
      r'C:\Program Files\NVIDIA Corporation\NVSMI\nvidia-smi.exe',
      r'C:\Windows\System32\nvidia-smi.exe',
    ];
    for (final executable in executables) {
      try {
        final result = await Process.run(executable, <String>[
          '--query-gpu=name',
          '--format=csv,noheader',
        ], stdoutEncoding: utf8).timeout(const Duration(seconds: 3));
        if (result.exitCode != 0) {
          continue;
        }
        final output = '${result.stdout}'.toLowerCase();
        final detected = output.contains('rtx');
        final gpuName = '${result.stdout}'.trim();
        AppLogger.instance.info(
          'RTX 预检：$executable 返回 $gpuName，判定 ${detected ? '可用' : '不是 RTX'}',
        );
        if (detected) {
          return true;
        }
        // 能跑 nvidia-smi 但不是 RTX，直接判定不可用，不再尝试其他路径。
        return false;
      } on ProcessException {
        continue;
      } on TimeoutException {
        AppLogger.instance.warn('RTX 预检：$executable 超时，判定不可用');
        return false;
      } on IOException {
        continue;
      }
    }
    AppLogger.instance.warn('RTX 预检：没有找到可用的 nvidia-smi，判定不可用');
    return false;
  }
}

/// 启动时预检一次，剧场页读取结果决定 RTX VSR 是否可选。
final FutureProvider<bool> rtxVsrSupportProvider = FutureProvider<bool>((ref) {
  return RtxVsrSupport.detect();
});
