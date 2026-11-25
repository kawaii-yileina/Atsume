import 'package:material_ui/material_ui.dart';

/// 本地后端的启动阶段。
enum BackendPhase {
  /// 还没有开始
  idle,

  /// 解析路径、创建目录
  preparing,

  /// 已创建进程或确认复用
  launching,

  /// 进程已启动，等待接口真正可用
  waiting,

  /// 接口已就绪
  ready,

  /// 启动失败，等待用户重试
  failed,
}

/// 启动页使用的不可变状态。
@immutable
class BackendBootState {
  const BackendBootState({
    this.phase = BackendPhase.idle,
    this.message = '等待启动',
    this.detail,
    this.port,
    this.dataDir,
    this.logPath,
    this.elapsed = Duration.zero,
  });

  static const Object _unset = Object();

  final BackendPhase phase;

  /// 面向用户的一句话状态
  final String message;

  /// 失败时的详细原因与日志尾部
  final String? detail;

  final int? port;
  final String? dataDir;
  final String? logPath;

  /// 本轮启动已等待的时间
  final Duration elapsed;

  bool get isBusy =>
      phase == BackendPhase.preparing ||
      phase == BackendPhase.launching ||
      phase == BackendPhase.waiting;

  bool get isReady => phase == BackendPhase.ready;

  bool get hasFailed => phase == BackendPhase.failed;

  BackendBootState copyWith({
    BackendPhase? phase,
    String? message,
    Object? detail = _unset,
    int? port,
    String? dataDir,
    String? logPath,
    Duration? elapsed,
  }) {
    return BackendBootState(
      phase: phase ?? this.phase,
      message: message ?? this.message,
      detail: identical(detail, _unset) ? this.detail : detail as String?,
      port: port ?? this.port,
      dataDir: dataDir ?? this.dataDir,
      logPath: logPath ?? this.logPath,
      elapsed: elapsed ?? this.elapsed,
    );
  }
}
