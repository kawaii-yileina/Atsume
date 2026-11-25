import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/player/render_target_policy.dart';

/// 窗口尺寸变化时只在必要时重建纹理或重挂 VSR 滤镜，避免画面反复卡顿。
void main() {
  group('输出纹理重建判断', () {
    test('首次设置尺寸必须重建', () {
      expect(
        outputResizeWorthRebuilding(
          appliedWidth: null,
          appliedHeight: null,
          width: 1280,
          height: 720,
        ),
        isTrue,
      );
    });

    test('4% 以内的小幅变化交给 Flutter 拉伸', () {
      expect(
        outputResizeWorthRebuilding(
          appliedWidth: 1280,
          appliedHeight: 720,
          width: 1320,
          height: 700,
        ),
        isFalse,
      );
    });

    test('明显放大或缩小仍然重建', () {
      expect(
        outputResizeWorthRebuilding(
          appliedWidth: 1280,
          appliedHeight: 720,
          width: 1920,
          height: 1080,
        ),
        isTrue,
      );
      expect(
        outputResizeWorthRebuilding(
          appliedWidth: 1920,
          appliedHeight: 1080,
          width: 1280,
          height: 720,
        ),
        isTrue,
      );
    });
  });

  group('VSR 滤镜重挂判断', () {
    test('还没有挂过滤镜时需要挂载', () {
      expect(
        shouldReapplyRtxScale(appliedScale: null, targetScale: 2),
        isTrue,
      );
    });

    test('窗口缩小或变化很小时沿用原倍率', () {
      expect(
        shouldReapplyRtxScale(appliedScale: 2, targetScale: 1.3),
        isFalse,
      );
      expect(
        shouldReapplyRtxScale(appliedScale: 2, targetScale: null),
        isFalse,
      );
      expect(
        shouldReapplyRtxScale(appliedScale: 2, targetScale: 2.1),
        isFalse,
      );
    });

    test('窗口明显变大时需要更高倍率', () {
      expect(
        shouldReapplyRtxScale(appliedScale: 1.3, targetScale: 2.6),
        isTrue,
      );
    });
  });
}
