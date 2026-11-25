import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:nexus_desktop/core/player/player_engine.dart';
import 'package:nexus_desktop/core/player/shader_library.dart';

/// 超分档位引用的资源必须随包存在，否则用户切到该档位才报错太晚。
void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('动漫链引用的 Anime4K 资源都存在', () async {
    for (final entry in ShaderLibrary.animeChains.entries) {
      expect(entry.value, isNotEmpty, reason: entry.key.label);
      for (final name in entry.value) {
        final data = await rootBundle.load('assets/shaders/anime4k/$name');
        expect(
          data.lengthInBytes,
          greaterThan(1000),
          reason: '${entry.key.label} 的 $name 内容不完整',
        );
      }
    }
    expect(ShaderLibrary.animeChains.containsKey(ShaderQuality.off), isFalse);
  });

  test('真人链只引用存在的 ArtCNN 资源，轻量档不加载 CNN', () async {
    expect(
      ShaderLibrary.liveActionChains[ShaderQuality.light],
      isEmpty,
      reason: '真人轻量档用 mpv 的 ewa_lanczossharp，不应加载着色器',
    );
    for (final entry in ShaderLibrary.liveActionChains.entries) {
      for (final name in entry.value) {
        final data = await rootBundle.load(
          'assets/shaders/live_action/$name',
        );
        expect(
          data.lengthInBytes,
          greaterThan(1000),
          reason: '${entry.key.label} 的 $name 内容不完整',
        );
      }
    }
    expect(
      ShaderLibrary.liveActionChains.containsKey(ShaderQuality.rtxVsr),
      isFalse,
      reason: 'RTX VSR 由驱动完成，不应有 GLSL 文件',
    );
  });

  test('按风格取链：动漫和真人互不混用', () {
    expect(
      ShaderLibrary.chainsFor(ShaderStyle.anime),
      same(ShaderLibrary.animeChains),
    );
    expect(
      ShaderLibrary.chainsFor(ShaderStyle.liveAction),
      same(ShaderLibrary.liveActionChains),
    );
    expect(
      ShaderLibrary.chainsFor(ShaderStyle.auto),
      same(ShaderLibrary.animeChains),
    );
  });
}
