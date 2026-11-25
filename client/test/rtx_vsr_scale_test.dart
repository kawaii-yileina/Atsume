import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/player/rtx_vsr_scale.dart';

/// VSR 倍率必须按实际渲染目标计算，避免“先放大再缩回”导致看不出效果。
void main() {
  test('目标窗口略大于视频时向下取到 0.1 倍', () {
    expect(
      computeRtxVsrScale(
        sourceWidth: 1920,
        sourceHeight: 1080,
        targetWidth: 2560,
        targetHeight: 1440,
      ),
      1.3,
    );
  });

  test('目标窗口不比视频大时返回 null，提示没有放大空间', () {
    expect(
      computeRtxVsrScale(
        sourceWidth: 1920,
        sourceHeight: 1080,
        targetWidth: 1600,
        targetHeight: 900,
      ),
      isNull,
    );
    expect(
      computeRtxVsrScale(
        sourceWidth: 1280,
        sourceHeight: 720,
        targetWidth: 1287,
        targetHeight: 724,
      ),
      isNull,
      reason: '只有 1.005 倍，驱动不会启动超分',
    );
    expect(
      computeRtxVsrScale(
        sourceWidth: 3840,
        sourceHeight: 2160,
        targetWidth: 3840,
        targetHeight: 2160,
      ),
      isNull,
      reason: '片源已经是目标分辨率',
    );
  });

  test('全屏 4K 播放 1080p 与 720p 使用不同倍率', () {
    expect(
      computeRtxVsrScale(
        sourceWidth: 1920,
        sourceHeight: 1080,
        targetWidth: 3840,
        targetHeight: 2160,
      ),
      2,
    );
    expect(
      computeRtxVsrScale(
        sourceWidth: 1280,
        sourceHeight: 720,
        targetWidth: 3840,
        targetHeight: 2160,
      ),
      3,
    );
  });

  test('倍率上限 4 倍，避免极小片源申请过大的输出', () {
    expect(
      computeRtxVsrScale(
        sourceWidth: 640,
        sourceHeight: 360,
        targetWidth: 3840,
        targetHeight: 2160,
      ),
      4,
    );
  });

  test('视频参数未就绪时使用默认 2 倍', () {
    expect(
      computeRtxVsrScale(
        sourceWidth: null,
        sourceHeight: null,
        targetWidth: 1920,
        targetHeight: 1080,
      ),
      2,
    );
  });
}
