import '../logging/app_logger.dart';

/// 启动阶段计时。
///
/// 只在内存里维护一个单调时钟，按阶段把“从 Dart 入口到此刻”的毫秒数写进日志。
/// 启动慢的问题不能靠体感判断，日志里有稳定的分段数据才能真正定位瓶颈；
/// 这些标记开销可以忽略，所以保留在正式版本里，出问题时有据可查。
class StartupTimeline {
  StartupTimeline._();

  static final Stopwatch _clock = Stopwatch()..start();

  /// 记录一个阶段，返回从 Dart 入口到该阶段经过的毫秒数。
  static int mark(String stage) {
    final elapsed = _clock.elapsedMilliseconds;
    if (AppLogger.instance.isInitialized) {
      AppLogger.instance.info('启动阶段「$stage」：${elapsed}ms');
    }
    return elapsed;
  }

  /// 从 Dart 入口到现在的毫秒数，用于汇总或断言。
  static int get elapsedMilliseconds => _clock.elapsedMilliseconds;
}
