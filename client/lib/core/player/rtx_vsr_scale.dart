import 'dart:math' show min;

/// 计算 RTX VSR 的放大倍率。
///
/// 驱动只有在“输出分辨率高于视频分辨率”时才真正启动超分；固定放大 2 倍
/// 会在窗口较小时先放大再缩回，用户几乎看不出变化。这里按实际渲染目标
/// 计算倍率，结果向下取到 0.1，避免超出目标后又被普通缩放缩回去。
///
/// 返回 `null` 表示当前窗口/全屏尺寸没有放大空间，调用方应提示用户全屏
/// 或换更低分辨率的片源。视频参数还没就绪时返回默认的 2 倍，交给后续校验。
double? computeRtxVsrScale({
  required int? sourceWidth,
  required int? sourceHeight,
  required int? targetWidth,
  required int? targetHeight,
}) {
  const double defaultScale = 2;
  const double minimumRatio = 1.05;

  if (sourceWidth == null ||
      sourceHeight == null ||
      targetWidth == null ||
      targetHeight == null ||
      sourceWidth <= 0 ||
      sourceHeight <= 0 ||
      targetWidth <= 0 ||
      targetHeight <= 0) {
    return defaultScale;
  }

  final ratio = min(targetWidth / sourceWidth, targetHeight / sourceHeight);
  if (ratio < minimumRatio) {
    return null;
  }
  final rounded = (ratio * 10).floor() / 10;
  return rounded.clamp(1.1, 4.0);
}
