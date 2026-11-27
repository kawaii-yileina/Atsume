import 'dart:io';

import 'package:flutter/services.dart';
import 'package:path/path.dart' as p;

import 'player_engine.dart';

/// 超分着色器管理。
///
/// mpv 的 `glsl-shaders` 只接受真实文件路径，不能直接读 Flutter asset，
/// 所以首次使用时把随包资源解压到数据目录，再返回文件列表。
///
/// 动漫使用 Anime4K：轻量 S 级，均衡 M 级，高清在 M 级放大后再还原一次。
/// 真人使用 ArtCNN：轻量直接用 mpv 的高质量缩放核，均衡 C4F16，高清 C4F32；
/// 不再套 Anime4K，避免把皮肤纹理磨成蜡像感。
class ShaderLibrary {
  ShaderLibrary({required this.targetDirectory});

  /// 解压根目录；内部再按 anime4k / live_action 分目录。
  final String targetDirectory;

  /// 动漫链：文件顺序即 mpv 执行顺序。
  static const Map<ShaderQuality, List<String>> animeChains =
      <ShaderQuality, List<String>>{
        ShaderQuality.light: <String>[
          'Anime4K_Clamp_Highlights.glsl',
          'Anime4K_Restore_CNN_S.glsl',
          'Anime4K_Upscale_CNN_x2_S.glsl',
        ],
        ShaderQuality.balanced: <String>[
          'Anime4K_Clamp_Highlights.glsl',
          'Anime4K_Restore_CNN_M.glsl',
          'Anime4K_Upscale_CNN_x2_M.glsl',
        ],
        ShaderQuality.high: <String>[
          'Anime4K_Clamp_Highlights.glsl',
          'Anime4K_Restore_CNN_M.glsl',
          'Anime4K_Upscale_CNN_x2_M.glsl',
          'Anime4K_Restore_CNN_M.glsl',
        ],
      };

  /// 真人链：轻量不加载 CNN，交给 mpv 的 ewa_lanczossharp；
  /// 均衡和高清用 ArtCNN（MIT），分别对应更轻和更重的模型。
  static const Map<ShaderQuality, List<String>> liveActionChains =
      <ShaderQuality, List<String>>{
        ShaderQuality.light: <String>[],
        ShaderQuality.balanced: <String>['ArtCNN_C4F16.glsl'],
        ShaderQuality.high: <String>['ArtCNN_C4F32.glsl'],
      };

  static Map<ShaderQuality, List<String>> chainsFor(ShaderStyle style) {
    return style == ShaderStyle.liveAction ? liveActionChains : animeChains;
  }

  /// 解压指定档位并返回着色器文件路径；关闭档或真人轻量档返回空列表。
  Future<List<String>> ensure(ShaderQuality quality, ShaderStyle style) async {
    final chain = chainsFor(style)[quality];
    if (chain == null || chain.isEmpty) {
      return const <String>[];
    }
    final assetDirectory = style == ShaderStyle.liveAction
        ? 'assets/shaders/live_action'
        : 'assets/shaders/anime4k';
    final directory = Directory(
      p.join(
        targetDirectory,
        style == ShaderStyle.liveAction ? 'live_action' : 'anime4k',
      ),
    );
    await directory.create(recursive: true);

    final paths = <String>[];
    for (final name in chain) {
      final file = File(p.join(directory.path, name));
      final data = await rootBundle.load('$assetDirectory/$name');
      final bytes = data.buffer.asUint8List(
        data.offsetInBytes,
        data.lengthInBytes,
      );
      // 文件被手动改过或换版本时覆盖，避免加载到半截内容。
      if (!await file.exists() || await file.length() != bytes.length) {
        await file.writeAsBytes(bytes, flush: true);
      }
      paths.add(file.path);
    }
    return paths;
  }
}
