/// 播放器渲染目标策略。
///
/// 窗口尺寸变化时，重建 mpv 输出纹理和重挂 VSR 滤镜都会让画面停顿一下。
/// 这里把“什么时候真的值得重建”的纯判断集中起来，方便单测；
/// 真正的重建动作仍然在 MediaKitPlayerEngine 里。
library;

/// 窗口尺寸变化是否值得重建输出纹理。
///
/// 每次重建都会销毁并重新注册 GPU 纹理，画面卡一下。尺寸差异在 4% 以内时
/// 交给 Flutter 拉伸即可，肉眼几乎看不出区别。
bool outputResizeWorthRebuilding({
  required int? appliedWidth,
  required int? appliedHeight,
  required int width,
  required int height,
  double tolerance = 0.04,
}) {
  if (appliedWidth == null || appliedHeight == null) {
    return true;
  }
  if (appliedWidth <= 0 || appliedHeight <= 0) {
    return true;
  }
  return (width - appliedWidth).abs() > appliedWidth * tolerance ||
      (height - appliedHeight).abs() > appliedHeight * tolerance;
}

/// 窗口变化后是否需要重新挂载 VSR 滤镜。
///
/// 窗口缩小时，现有的放大倍率仍然大于显示尺寸，继续沿用原滤镜即可；
/// 只有窗口明显变大、现有倍率不够用时才重挂，避免拖拽窗口时反复重建滤镜。
/// `targetScale` 为 null 表示窗口已经不比视频大，同样不需要重挂。
bool shouldReapplyRtxScale({
  required double? appliedScale,
  required double? targetScale,
  double minimumIncrease = 0.15,
}) {
  if (appliedScale == null) {
    return true;
  }
  if (targetScale == null) {
    return false;
  }
  return targetScale > appliedScale + minimumIncrease;
}
