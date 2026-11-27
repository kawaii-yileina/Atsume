import 'dart:async';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:path/path.dart' as p;

import '../../core/backend/backend_controller.dart';
import '../../core/player/player_engine.dart';
import '../../core/player/player_engine_provider.dart';
import '../../core/player/player_source.dart';
import '../../design/tokens.dart';
import '../shared/status_tag.dart';

/// 媒体内核验证页（临时页面）。
///
/// 只通过 [PlayerEngine] 操作播放器，不直接依赖 media_kit。
/// 以后替换 libmpv 或渲染管线时，这个页面不需要改。
class PlayerProbePage extends ConsumerStatefulWidget {
  const PlayerProbePage({
    super.key,
    this.initialUrl,
    this.initialReferer,
    this.autoPlay = false,
    this.autoEnableShader = false,
    this.initialShaderQuality = ShaderQuality.balanced,
    this.initialShaderStyle = ShaderStyle.anime,
    this.autoScreenshot = false,
    this.cycleSeconds = 0,
    this.pauseAt,
  });

  final String? initialUrl;
  final String? initialReferer;
  final bool autoPlay;
  final bool autoEnableShader;

  /// 自动开启超分时使用的档位，开发期用 `--shader-quality=high` 回归 L 级链。
  final ShaderQuality initialShaderQuality;

  /// 开发期强制超分风格，用于对比 Anime4K 与真人 ArtCNN 链。
  final ShaderStyle initialShaderStyle;

  /// 自动在开播几秒后截一张图，用于验证 libmpv 截图链路。
  final bool autoScreenshot;

  /// 大于 0 时按该间隔轮换预设片源（含 720p / 1080p / 4K / HLS），
  /// 用于回归“切换不同分辨率片源”时的稳定性。只在开发探针页生效。
  final int cycleSeconds;

  /// 开发期固定到某一帧再暂停，用于对比不同超分算法的同一画面。
  final Duration? pauseAt;

  static Route<void> route() {
    return MaterialPageRoute<void>(
      builder: (context) => const PlayerProbePage(),
    );
  }

  @override
  ConsumerState<PlayerProbePage> createState() => _PlayerProbePageState();
}

class _PlayerProbePageState extends ConsumerState<PlayerProbePage> {
  static const String _defaultUrl =
      'https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8';

  late final PlayerEngine _engine;
  final TextEditingController _urlController = TextEditingController(
    text: _defaultUrl,
  );
  final TextEditingController _refererController = TextEditingController();

  final List<StreamSubscription<dynamic>> _subscriptions =
      <StreamSubscription<dynamic>>[];
  Timer? _statsTimer;
  Timer? _cycleTimer;
  int _cycleIndex = 0;

  String? _error;
  String _stats = '等待播放';
  String? _screenshotPath;
  bool _opening = false;
  bool _shaderBusy = false;
  ShaderQuality _shaderQuality = ShaderQuality.off;
  bool _statsBusy = false;
  bool _playing = false;
  Duration _position = Duration.zero;
  Duration _duration = Duration.zero;

  @override
  void initState() {
    super.initState();
    if (widget.initialUrl != null) {
      _urlController.text = widget.initialUrl!;
    }
    if (widget.initialReferer != null) {
      _refererController.text = widget.initialReferer!;
    }

    _engine = ref.read(playerEngineFactoryProvider)();

    _subscriptions.add(
      _engine.errorStream.listen((message) {
        if (!mounted) {
          return;
        }
        setState(() {
          _error = message;
          _opening = false;
        });
      }),
    );
    _subscriptions.add(
      _engine.playingStream.listen((value) {
        if (mounted) {
          setState(() => _playing = value);
        }
      }),
    );
    _subscriptions.add(
      _engine.positionStream.listen((value) {
        if (mounted) {
          setState(() => _position = value);
        }
      }),
    );
    _subscriptions.add(
      _engine.durationStream.listen((value) {
        if (mounted) {
          setState(() => _duration = value);
        }
      }),
    );

    unawaited(_engine.initialize());
    _statsTimer = Timer.periodic(
      const Duration(seconds: 1),
      (_) => unawaited(_refreshStats()),
    );

    if (widget.autoPlay) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        unawaited(_open());
      });
    }
    if (widget.cycleSeconds > 0) {
      _cycleTimer = Timer.periodic(
        Duration(seconds: widget.cycleSeconds),
        (_) => _cycleNext(),
      );
    }
  }

  /// 回归用：720p → 4K → 1080p → 本地 HLS 循环，覆盖纹理升/降分辨率。
  void _cycleNext() {
    const presets = <({String url, String referer})>[
      (
        url: 'http://127.0.0.1:8123/720p.mp4',
        referer: 'https://atsume.test/player',
      ),
      (
        url: 'http://127.0.0.1:8123/4k.mp4',
        referer: 'https://atsume.test/player',
      ),
      (
        url: 'http://127.0.0.1:8123/still1080.mp4',
        referer: 'https://atsume.test/player',
      ),
      (
        url: 'http://127.0.0.1:8123/hls/index.m3u8',
        referer: 'https://atsume.test/player',
      ),
    ];
    final preset = presets[_cycleIndex % presets.length];
    _cycleIndex++;
    _usePreset(url: preset.url, referer: preset.referer);
  }

  Future<void> _open() async {
    final url = _urlController.text.trim();
    if (url.isEmpty) {
      setState(() => _error = '请先填写播放地址');
      return;
    }

    setState(() {
      _opening = true;
      _error = null;
      _screenshotPath = null;
    });

    try {
      final referer = _refererController.text.trim();
      final headers = <String, String>{
        // 部分源会检查 UA，和普通浏览器保持一致。
        'User-Agent':
            'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 '
            '(KHTML, like Gecko) Chrome/124.0 Safari/537.36',
        if (referer.isNotEmpty) 'Referer': referer,
      };
      await _engine.open(PlayerSource(url: url, headers: headers));
      if (!mounted) {
        return;
      }
      setState(() => _opening = false);
      if (widget.autoEnableShader && _shaderQuality == ShaderQuality.off) {
        await _applyShaderQuality(widget.initialShaderQuality);
      }
      final pauseAt = widget.pauseAt;
      if (pauseAt != null) {
        // 先定位再暂停；暂停后截图才是同一帧，方便比较超分效果。
        await _engine.seek(pauseAt);
        if (_engine.isPlaying) {
          await _engine.playOrPause();
        }
      }
      if (widget.autoScreenshot) {
        Timer(const Duration(seconds: 3), () {
          if (mounted) {
            unawaited(_takeScreenshot());
          }
        });
      }
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _opening = false;
        _error = '打开失败：$error';
      });
    }
  }

  Future<void> _toggleShader() async {
    final next = _shaderQuality == ShaderQuality.off
        ? ShaderQuality.balanced
        : ShaderQuality.off;
    await _applyShaderQuality(next);
  }

  Future<void> _applyShaderQuality(ShaderQuality quality) async {
    if (_shaderBusy) {
      return;
    }
    setState(() => _shaderBusy = true);

    try {
      final result = await _engine.setShaderQuality(
        quality,
        style: widget.initialShaderStyle,
      );
      if (mounted) {
        setState(() => _shaderQuality = result.quality);
      }
    } catch (error) {
      if (mounted) {
        setState(() => _error = '超分切换失败：$error');
      }
    } finally {
      if (mounted) {
        setState(() => _shaderBusy = false);
      }
    }
  }

  Future<void> _refreshStats() async {
    if (_statsBusy) {
      return;
    }
    _statsBusy = true;
    try {
      final diagnostics = await _engine.readDiagnostics();
      final lines = <String>[
        'libmpv   ${_orDash(diagnostics.mpvVersion)}',
        '解码     ${_orDash(diagnostics.hardwareDecoder)}',
        '画面     ${diagnostics.resolution ?? '—'}  ${diagnostics.pixelFormat}',
        '帧率     ${_orDash(diagnostics.videoFps)}'
            '${diagnostics.containerFps.isEmpty ? '' : ' / 容器 ${diagnostics.containerFps}'}',
        '丢帧     ${diagnostics.droppedFrames?.toString() ?? '—'}',
        '着色器   ${diagnostics.shaderCount > 0 ? '已启用 ${diagnostics.shaderCount} 个' : '关闭'}',
      ];
      final next = lines.join('\n');
      if (mounted && next != _stats) {
        setState(() => _stats = next);
      }
    } finally {
      _statsBusy = false;
    }
  }

  Future<void> _takeScreenshot() async {
    try {
      final bytes = await _engine.takeScreenshotPng();
      if (bytes == null) {
        throw StateError('libmpv 没有返回图像数据');
      }
      final dataDir = ref.read(backendServiceProvider).paths.dataDir;
      final directory = Directory(p.join(dataDir, 'screenshots'));
      await directory.create(recursive: true);
      final file = File(
        p.join(
          directory.path,
          'probe-${DateTime.now().millisecondsSinceEpoch}.png',
        ),
      );
      await file.writeAsBytes(bytes, flush: true);
      if (mounted) {
        setState(() => _screenshotPath = file.path);
      }
    } catch (error) {
      if (mounted) {
        setState(() => _error = '截图失败：$error');
      }
    }
  }

  void _usePreset({required String url, String referer = ''}) {
    _urlController.text = url;
    _refererController.text = referer;
    unawaited(_open());
  }

  @override
  void dispose() {
    _statsTimer?.cancel();
    _cycleTimer?.cancel();
    for (final subscription in _subscriptions) {
      unawaited(subscription.cancel());
    }
    unawaited(_engine.dispose());
    _urlController.dispose();
    _refererController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final playing = _playing || _engine.isPlaying;

    return Scaffold(
      body: LayoutBuilder(
        builder: (context, constraints) {
          final horizontal = constraints.maxWidth < 900 ? 20.0 : 36.0;
          return Align(
            alignment: Alignment.topCenter,
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 1160),
              child: Padding(
                padding: EdgeInsets.fromLTRB(horizontal, 20, horizontal, 24),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Row(
                      children: <Widget>[
                        IconButton(
                          onPressed: () => Navigator.of(context).maybePop(),
                          tooltip: '返回',
                          icon: Icon(
                            Icons.arrow_back,
                            size: 18,
                            color: colors.muted,
                          ),
                        ),
                        const SizedBox(width: 6),
                        Text('媒体内核验证', style: textTheme.displaySmall),
                        const SizedBox(width: 12),
                        Text('临时页面', style: textTheme.labelSmall),
                        const Spacer(),
                        StatusTag(
                          label: _opening
                              ? '正在打开'
                              : playing
                              ? '播放中'
                              : '待播放',
                          tone: _opening
                              ? StatusTone.active
                              : playing
                              ? StatusTone.active
                              : StatusTone.idle,
                        ),
                      ],
                    ),
                    const SizedBox(height: 12),
                    Container(height: 1, color: colors.strong),
                    Expanded(
                      child: SingleChildScrollView(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: <Widget>[
                            const SizedBox(height: 20),
                            _buildStage(colors),
                            const SizedBox(height: 12),
                            _buildTransport(colors, textTheme),
                            const SizedBox(height: 18),
                            _buildSourceForm(colors, textTheme),
                            if (_error != null) ...<Widget>[
                              const SizedBox(height: 14),
                              Container(
                                width: double.infinity,
                                padding: const EdgeInsets.all(12),
                                decoration: BoxDecoration(
                                  border: Border.all(
                                    color: colors.danger.withValues(alpha: 0.5),
                                  ),
                                ),
                                child: SelectableText(
                                  _error!,
                                  style: textTheme.labelMedium?.copyWith(
                                    color: colors.danger,
                                    height: 1.5,
                                  ),
                                ),
                              ),
                            ],
                            const SizedBox(height: 18),
                            _buildStats(colors, textTheme),
                            if (_screenshotPath != null) ...<Widget>[
                              const SizedBox(height: 10),
                              SelectableText(
                                '截图：${_screenshotPath!}',
                                style: textTheme.labelMedium?.copyWith(
                                  fontSize: 11,
                                ),
                              ),
                            ],
                            const SizedBox(height: 16),
                            Text(
                              '临时页面：验证 libmpv 纹理、HLS、Referer 与 Anime4K。'
                              '验证通过后替换为剧场播放页。',
                              style: textTheme.bodySmall,
                            ),
                            const SizedBox(height: 8),
                          ],
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          );
        },
      ),
    );
  }

  Widget _buildStage(AtsumeColors colors) {
    return Container(
      constraints: const BoxConstraints(maxWidth: 860),
      decoration: BoxDecoration(
        border: Border.all(color: colors.strong),
        color: const Color(0xFF0B0E11),
      ),
      child: AspectRatio(
        aspectRatio: 16 / 9,
        child: _engine.buildVideoSurface(),
      ),
    );
  }

  Widget _buildTransport(AtsumeColors colors, TextTheme textTheme) {
    final max = _duration.inMilliseconds == 0
        ? 1.0
        : _duration.inMilliseconds.toDouble();
    final value = _position.inMilliseconds.clamp(0, max.toInt()).toDouble();

    return Column(
      children: <Widget>[
        Row(
          children: <Widget>[
            IconButton(
              onPressed: () => unawaited(_engine.playOrPause()),
              tooltip: _playing ? '暂停' : '播放',
              icon: Icon(
                _playing ? Icons.pause : Icons.play_arrow,
                color: colors.ink,
              ),
            ),
            IconButton(
              onPressed: () => unawaited(_engine.stop()),
              tooltip: '停止',
              icon: Icon(Icons.stop, size: 18, color: colors.muted),
            ),
            const SizedBox(width: 8),
            Text(
              '${_format(_position)} / ${_format(_duration)}',
              style: textTheme.labelMedium,
            ),
            const Spacer(),
            TextButton(
              onPressed: _shaderBusy ? null : _toggleShader,
              child: Text(
                _shaderBusy
                    ? '切换中…'
                    : '超分 ${_shaderQuality == ShaderQuality.off ? '关' : _shaderQuality.label}',
              ),
            ),
            TextButton(onPressed: _takeScreenshot, child: const Text('截图')),
            TextButton(onPressed: _open, child: const Text('重载')),
          ],
        ),
        SliderTheme(
          data: SliderThemeData(
            trackHeight: 2,
            activeTrackColor: colors.accent,
            inactiveTrackColor: colors.strong,
            thumbColor: colors.accent,
            overlayColor: colors.accent.withValues(alpha: 0.12),
            thumbShape: const RoundSliderThumbShape(enabledThumbRadius: 4),
            overlayShape: const RoundSliderOverlayShape(overlayRadius: 12),
          ),
          child: Slider(
            value: value,
            max: max,
            onChanged: (next) {
              unawaited(_engine.seek(Duration(milliseconds: next.round())));
            },
          ),
        ),
      ],
    );
  }

  Widget _buildSourceForm(AtsumeColors colors, TextTheme textTheme) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            SizedBox(width: 56, child: Text('地址', style: textTheme.labelSmall)),
            Expanded(
              child: TextField(
                controller: _urlController,
                style: textTheme.labelMedium?.copyWith(fontSize: 12),
                decoration: const InputDecoration(
                  isDense: true,
                  border: UnderlineInputBorder(),
                  hintText: 'HLS / MP4 地址',
                ),
                onSubmitted: (_) => _open(),
              ),
            ),
            const SizedBox(width: 12),
            OutlinedButton(
              onPressed: _opening ? null : _open,
              style: OutlinedButton.styleFrom(
                foregroundColor: colors.accent,
                side: BorderSide(color: colors.accent),
                shape: const RoundedRectangleBorder(
                  borderRadius: AtsumeRadii.md,
                ),
                padding: const EdgeInsets.symmetric(
                  horizontal: 18,
                  vertical: 12,
                ),
              ),
              child: Text(_opening ? '打开中…' : '播放'),
            ),
          ],
        ),
        const SizedBox(height: 8),
        Row(
          children: <Widget>[
            SizedBox(
              width: 56,
              child: Text('Referer', style: textTheme.labelSmall),
            ),
            Expanded(
              child: TextField(
                controller: _refererController,
                style: textTheme.labelMedium?.copyWith(fontSize: 12),
                decoration: const InputDecoration(
                  isDense: true,
                  border: UnderlineInputBorder(),
                  hintText: '可留空；本地测试填 https://atsume.test/player',
                ),
              ),
            ),
          ],
        ),
        const SizedBox(height: 12),
        Wrap(
          spacing: 8,
          runSpacing: 6,
          children: <Widget>[
            _PresetButton(
              label: 'HLS 1080p',
              onPressed: () => _usePreset(url: _defaultUrl),
            ),
            _PresetButton(
              label: '本地 720p + Referer',
              onPressed: () => _usePreset(
                url: 'http://127.0.0.1:8123/720p.mp4',
                referer: 'https://atsume.test/player',
              ),
            ),
            _PresetButton(
              label: '本地 4K + Referer',
              onPressed: () => _usePreset(
                url: 'http://127.0.0.1:8123/4k.mp4',
                referer: 'https://atsume.test/player',
              ),
            ),
            _PresetButton(
              label: '清空 Referer',
              onPressed: () => _refererController.clear(),
            ),
          ],
        ),
      ],
    );
  }

  Widget _buildStats(AtsumeColors colors, TextTheme textTheme) {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
      decoration: BoxDecoration(
        color: colors.panel,
        border: Border(
          top: BorderSide(color: colors.hairline),
          bottom: BorderSide(color: colors.hairline),
        ),
      ),
      child: SelectableText(
        _stats,
        style: textTheme.labelMedium?.copyWith(
          fontSize: 11.5,
          height: 1.75,
          color: colors.ink,
        ),
      ),
    );
  }

  static String _orDash(String value) => value.isEmpty ? '—' : value;

  static String _format(Duration value) {
    final total = value.inSeconds;
    final minutes = (total ~/ 60).toString().padLeft(2, '0');
    final seconds = (total % 60).toString().padLeft(2, '0');
    return '$minutes:$seconds';
  }
}

class _PresetButton extends StatelessWidget {
  const _PresetButton({required this.label, required this.onPressed});

  final String label;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    return TextButton(
      onPressed: onPressed,
      style: TextButton.styleFrom(
        foregroundColor: colors.muted,
        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
        minimumSize: Size.zero,
        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
        textStyle: Theme.of(context).textTheme.bodySmall,
      ),
      child: Text(label),
    );
  }
}
