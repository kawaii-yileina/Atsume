import 'package:file_selector/file_selector.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:path/path.dart' as p;

import '../../../core/backend/backend_paths.dart';
import '../../../core/image/disk_image_cache.dart';
import '../../../core/logging/diagnostic_bundle.dart';
import '../../../core/network/system_proxy.dart';
import '../../../core/platform/external_links.dart';
import '../../../core/player/player_engine.dart';
import '../../../core/player/rtx_vsr_support.dart';
import '../../../core/settings/app_settings.dart';
import '../../../design/atsume_toast.dart';
import '../../../design/tokens.dart';
import '../catalog/data/work_detail_cache.dart';

/// 应用设置：网络代理与下载目录。
Future<void> showDownloadSettingsDialog(BuildContext context) {
  return showDialog<void>(
    context: context,
    barrierColor: const Color(0x55000000),
    builder: (context) => const _AppSettingsDialog(),
  );
}

class _AppSettingsDialog extends ConsumerStatefulWidget {
  const _AppSettingsDialog();

  @override
  ConsumerState<_AppSettingsDialog> createState() => _AppSettingsDialogState();
}

class _AppSettingsDialogState extends ConsumerState<_AppSettingsDialog> {
  late ProxyMode _mode;
  late final TextEditingController _hostController;
  late final TextEditingController _portController;
  late final TextEditingController _mirrorController;
  late ShaderQuality _defaultQuality;
  late bool _autoStyle;
  late ShaderStyle _style;

  @override
  void initState() {
    super.initState();
    final settings = ref.read(appSettingsProvider);
    _mode = settings.proxyMode;
    _hostController = TextEditingController(text: settings.proxyHost);
    _portController = TextEditingController(
      text: settings.proxyPort > 0 ? '${settings.proxyPort}' : '',
    );
    _mirrorController = TextEditingController(text: settings.bangumiMirror);
    _defaultQuality = settings.defaultShaderQuality;
    _autoStyle = settings.autoShaderStyle;
    _style = settings.forcedShaderStyle;
  }

  @override
  void dispose() {
    _hostController.dispose();
    _portController.dispose();
    _mirrorController.dispose();
    super.dispose();
  }

  Future<void> _saveProxy() async {
    final settings = ref.read(appSettingsProvider);
    final host = _hostController.text.trim();
    final port = int.tryParse(_portController.text.trim()) ?? 0;
    if (_mode == ProxyMode.manual &&
        (host.isEmpty || port <= 0 || port > 65535)) {
      AtsumeToast.show(context, '请填写有效的代理地址和端口', tone: AtsumeToastTone.error);
      return;
    }
    await settings.updateProxy(mode: _mode, host: host, port: port);
    if (!mounted) {
      return;
    }
    if (settings.saveWarning != null) {
      AtsumeToast.show(context, settings.saveWarning!, tone: AtsumeToastTone.error);
      return;
    }
    AtsumeToast.show(
      context,
      '代理设置已保存。图片立即生效；搜索与视频代理在重启应用后生效。',
      duration: const Duration(seconds: 4),
    );
  }

  Future<void> _saveMirror() async {
    final value = _mirrorController.text.trim();
    if (value.isNotEmpty) {
      final uri = Uri.tryParse(value);
      if (uri == null ||
          (uri.scheme != 'http' && uri.scheme != 'https') ||
          uri.host.isEmpty) {
        AtsumeToast.show(
          context,
          '镜像地址需要以 http:// 或 https:// 开头',
          tone: AtsumeToastTone.error,
        );
        return;
      }
    }
    final settings = ref.read(appSettingsProvider);
    await settings.updateBangumiMirror(value);
    if (!mounted) {
      return;
    }
    if (settings.saveWarning != null) {
      AtsumeToast.show(context, settings.saveWarning!, tone: AtsumeToastTone.error);
      return;
    }
    AtsumeToast.show(
      context,
      value.isEmpty ? '已恢复官方地址，重启应用后生效。' : '镜像地址已保存，重启应用后生效。',
    );
  }

  Future<void> _saveShader() async {
    final settings = ref.read(appSettingsProvider);
    await settings.updateShaderPreferences(
      quality: _defaultQuality,
      autoStyle: _autoStyle,
      style: _style,
    );
    if (!mounted) {
      return;
    }
    if (settings.saveWarning != null) {
      AtsumeToast.show(context, settings.saveWarning!, tone: AtsumeToastTone.error);
      return;
    }
    AtsumeToast.show(context, '超分默认设置已保存，下次打开播放器生效。');
  }

  Future<void> _copyDiagnostics() async {
    final report = await buildDiagnosticReport(
      dataDir: BackendPaths.resolve().dataDir,
    );
    await Clipboard.setData(ClipboardData(text: report));
    if (!mounted) {
      return;
    }
    AtsumeToast.show(context, '诊断报告已复制。已去掉 Cookie、Token 等敏感内容。');
  }

  Future<void> _openLogs() async {
    final logDir = p.join(BackendPaths.resolve().dataDir, 'logs');
    final opened = await openDirectory(logDir);
    if (!opened && mounted) {
      AtsumeToast.show(
        context,
        '日志目录还不存在，先正常使用一次应用再试。',
        tone: AtsumeToastTone.warning,
      );
    }
  }

  /// 部署配置目录；后端首次启动会在这里生成 atsume.yml 模板。
  String get _configDir => p.join(BackendPaths.resolve().dataDir, 'config');

  Future<void> _openConfigDir() async {
    final opened = await openDirectory(_configDir);
    if (!opened && mounted) {
      AtsumeToast.show(
        context,
        '配置目录还未生成，启动一次应用后再试。',
        tone: AtsumeToastTone.warning,
      );
    }
  }

  /// 清理封面磁盘缓存；下次打开页面时会重新下载。
  Future<void> _clearImageCache() async {
    final before = await appDiskImageCache.currentBytes();
    await appDiskImageCache.clear();
    if (!mounted) {
      return;
    }
    AtsumeToast.show(context, '已清理 ${_formatBytes(before)} 封面缓存。');
  }

  /// 清理作品详情快照；不影响收藏、观看记录和数据库里的其它数据。
  Future<void> _clearDetailCache() async {
    await ref.read(workDetailCacheStoreProvider).clear();
    if (!mounted) {
      return;
    }
    AtsumeToast.show(context, '已清理作品详情缓存。');
  }

  String _formatBytes(int bytes) {
    if (bytes >= 1024 * 1024) {
      return '${(bytes / (1024 * 1024)).toStringAsFixed(1)} MB';
    }
    if (bytes >= 1024) {
      return '${(bytes / 1024).toStringAsFixed(0)} KB';
    }
    return '$bytes B';
  }

  @override
  Widget build(BuildContext context) {
    final settings = ref.watch(appSettingsProvider);
    final rtxAvailable =
        ref.watch(rtxVsrSupportProvider).asData?.value ?? false;
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    Future<void> chooseDownloadDir() async {
      final path = await getDirectoryPath(
        initialDirectory: settings.downloadDir,
        confirmButtonText: '使用这个目录',
      );
      if (path == null) {
        return;
      }
      final saved = await settings.setDownloadDir(path);
      if (!saved && context.mounted) {
        AtsumeToast.show(context, settings.saveWarning ?? '下载目录保存失败',
            tone: AtsumeToastTone.error);
      }
    }

    return AlertDialog(
      backgroundColor: colors.panel,
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
      title: Text('设置', style: textTheme.titleMedium),
      content: SizedBox(
        width: 520,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text('网络代理', style: textTheme.labelSmall),
              const SizedBox(height: 10),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: <Widget>[
                  for (final mode in ProxyMode.values)
                    ChoiceChip(
                      label: Text(mode.label),
                      selected: _mode == mode,
                      onSelected: (_) => setState(() => _mode = mode),
                      showCheckmark: false,
                      labelStyle: textTheme.bodySmall?.copyWith(
                        color: _mode == mode ? colors.onAccent : colors.ink,
                      ),
                      selectedColor: colors.accent,
                      backgroundColor: colors.ground,
                      side: BorderSide(color: colors.hairline),
                      shape: const RoundedRectangleBorder(
                        borderRadius: AtsumeRadii.pill,
                      ),
                    ),
                ],
              ),
              if (_mode == ProxyMode.manual) ...<Widget>[
                const SizedBox(height: 12),
                Row(
                  children: <Widget>[
                    Expanded(
                      flex: 3,
                      child: TextField(
                        controller: _hostController,
                        decoration: const InputDecoration(
                          labelText: '代理地址',
                          hintText: '127.0.0.1',
                          isDense: true,
                        ),
                      ),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      flex: 2,
                      child: TextField(
                        controller: _portController,
                        keyboardType: TextInputType.number,
                        decoration: const InputDecoration(
                          labelText: '端口',
                          hintText: '7890',
                          isDense: true,
                        ),
                      ),
                    ),
                  ],
                ),
              ],
              const SizedBox(height: 8),
              Text(switch (_mode) {
                ProxyMode.system => '跟随 Windows 系统代理；系统没有开启代理时直接连接。',
                ProxyMode.direct => '不使用任何代理。适合所有站点都能直连的网络。',
                ProxyMode.manual =>
                  '使用上面填写的 HTTP 代理；agedm.io 等脚本声明的直连站点仍会绕过代理。',
              }, style: textTheme.bodySmall?.copyWith(color: colors.muted)),
              const SizedBox(height: 10),
              Align(
                alignment: Alignment.centerLeft,
                child: FilledButton(
                  onPressed: _saveProxy,
                  child: const Text('保存代理设置'),
                ),
              ),
              const SizedBox(height: 18),
              Divider(color: colors.hairline, height: 1),
              const SizedBox(height: 18),
              Text('Bangumi 访问', style: textTheme.labelSmall),
              const SizedBox(height: 10),
              TextField(
                key: const ValueKey<String>('bangumi-mirror-field'),
                controller: _mirrorController,
                decoration: const InputDecoration(
                  labelText: '镜像地址（可选）',
                  hintText: 'https://api.bangumi.lat',
                  helperText: '留空使用官方域名；填写后目录、搜索、详情和封面都走镜像。',
                  isDense: true,
                ),
              ),
              const SizedBox(height: 8),
              Text(
                '官方接口在部分网络下会被阻断。镜像可用性由镜像提供方决定，'
                '本应用不保证长期可用；也可以改用上方代理。',
                style: textTheme.bodySmall?.copyWith(color: colors.muted),
              ),
              const SizedBox(height: 10),
              Align(
                alignment: Alignment.centerLeft,
                child: FilledButton(
                  onPressed: _saveMirror,
                  child: const Text('保存镜像设置'),
                ),
              ),
              const SizedBox(height: 18),
              Divider(color: colors.hairline, height: 1),
              const SizedBox(height: 18),
              Text('播放与超分', style: textTheme.labelSmall),
              const SizedBox(height: 10),
              Text(
                '默认档位',
                style: textTheme.bodySmall?.copyWith(color: colors.muted),
              ),
              const SizedBox(height: 8),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: <Widget>[
                  for (final quality in ShaderQuality.values)
                    ChoiceChip(
                      label: Text(
                        quality == ShaderQuality.rtxVsr && !rtxAvailable
                            ? '${quality.label}（不可用）'
                            : quality.label,
                      ),
                      selected: _defaultQuality == quality,
                      onSelected:
                          quality == ShaderQuality.rtxVsr && !rtxAvailable
                          ? null
                          : (_) => setState(() => _defaultQuality = quality),
                      showCheckmark: false,
                      labelStyle: textTheme.bodySmall?.copyWith(
                        color: _defaultQuality == quality
                            ? colors.onAccent
                            : quality == ShaderQuality.rtxVsr && !rtxAvailable
                            ? colors.muted
                            : colors.ink,
                      ),
                      selectedColor: colors.accent,
                      backgroundColor: colors.ground,
                      side: BorderSide(color: colors.hairline),
                      shape: const RoundedRectangleBorder(
                        borderRadius: AtsumeRadii.pill,
                      ),
                    ),
                ],
              ),
              const SizedBox(height: 8),
              Text(
                '默认档位选“关闭”即可默认不开启超分。'
                'RTX VSR 需要 NVIDIA RTX 显卡并开启驱动超分，更适合实拍；'
                '动漫内容会自动改用 Anime4K，不支持时回退真人均衡档。',
                style: textTheme.bodySmall?.copyWith(color: colors.muted),
              ),
              const SizedBox(height: 12),
              SwitchListTile.adaptive(
                value: _autoStyle,
                onChanged: (value) => setState(() => _autoStyle = value),
                contentPadding: EdgeInsets.zero,
                title: Text('按片种自动选择超分风格', style: textTheme.bodySmall),
                subtitle: Text(
                  '动漫用 Anime4K，影视剧用真人链；影视区里的动漫可在播放设置里临时覆盖。',
                  style: textTheme.bodySmall?.copyWith(color: colors.muted),
                ),
              ),
              if (!_autoStyle) ...<Widget>[
                const SizedBox(height: 6),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: <Widget>[
                    for (final style in ShaderStyle.values)
                      if (style != ShaderStyle.auto)
                        ChoiceChip(
                          label: Text(style.label),
                          selected: _style == style,
                          onSelected: (_) => setState(() => _style = style),
                          showCheckmark: false,
                          labelStyle: textTheme.bodySmall?.copyWith(
                            color: _style == style
                                ? colors.onAccent
                                : colors.ink,
                          ),
                          selectedColor: colors.accent,
                          backgroundColor: colors.ground,
                          side: BorderSide(color: colors.hairline),
                          shape: const RoundedRectangleBorder(
                            borderRadius: AtsumeRadii.pill,
                          ),
                        ),
                  ],
                ),
              ],
              const SizedBox(height: 10),
              Align(
                alignment: Alignment.centerLeft,
                child: FilledButton(
                  onPressed: _saveShader,
                  child: const Text('保存播放设置'),
                ),
              ),
              const SizedBox(height: 18),
              Divider(color: colors.hairline, height: 1),
              const SizedBox(height: 18),
              Text('性能与内存', style: textTheme.labelSmall),
              const SizedBox(height: 6),
              SwitchListTile.adaptive(
                key: const ValueKey<String>('low-memory-switch'),
                value: settings.lowMemoryMode,
                onChanged: (value) async {
                  final saved = await settings.updateLowMemoryMode(value);
                  if (!saved && context.mounted) {
                    AtsumeToast.show(context,
                        settings.saveWarning ?? '低内存模式保存失败',
                        tone: AtsumeToastTone.error);
                  }
                },
                contentPadding: EdgeInsets.zero,
                title: Text('低内存模式', style: textTheme.bodySmall),
                subtitle: Text(
                  '限制图片内存缓存，并在切换页签后释放离开的页面。'
                  '内存较小的机器更稳；代价是切回旧页签要重新构建一次。',
                  style: textTheme.bodySmall?.copyWith(color: colors.muted),
                ),
              ),
              const SizedBox(height: 4),
              Text(
                '图片与详情有本地磁盘缓存，重新进入通常仍然很快；'
                '如果切换页签后明显变慢，关闭这个模式即可。',
                style: textTheme.bodySmall?.copyWith(color: colors.muted),
              ),
              const SizedBox(height: 8),
              Wrap(
                spacing: 8,
                children: <Widget>[
                  TextButton(
                    onPressed: _clearImageCache,
                    child: const Text('清理图片缓存'),
                  ),
                  TextButton(
                    onPressed: _clearDetailCache,
                    child: const Text('清理详情缓存'),
                  ),
                ],
              ),
              const SizedBox(height: 18),
              Divider(color: colors.hairline, height: 1),
              const SizedBox(height: 18),
              Text('下载目录', style: textTheme.labelSmall),
              const SizedBox(height: 8),
              Container(
                width: double.infinity,
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 12,
                ),
                decoration: BoxDecoration(
                  color: colors.ground,
                  borderRadius: AtsumeRadii.md,
                  border: Border.all(color: colors.hairline),
                ),
                child: SelectableText(
                  settings.downloadDir,
                  style: textTheme.bodySmall?.copyWith(
                    fontFamily: AtsumeFonts.mono,
                    fontSize: 11.5,
                  ),
                ),
              ),
              const SizedBox(height: 10),
              Text(
                settings.hasCustomDownloadDir
                    ? '已使用自定义目录；图片和能直接下载的视频会保存到这里。'
                    : '未设置时使用用户目录下的 Downloads\\Atsume。',
                style: textTheme.bodySmall?.copyWith(color: colors.muted),
              ),
              const SizedBox(height: 6),
              Text(
                '第一次下载前会提醒一次，之后可在本页修改。',
                style: textTheme.bodySmall?.copyWith(color: colors.muted),
              ),
              const SizedBox(height: 8),
              Wrap(
                spacing: 8,
                children: <Widget>[
                  OutlinedButton(
                    onPressed: chooseDownloadDir,
                    child: const Text('选择文件夹'),
                  ),
                  TextButton(
                    onPressed: () async {
                      final saved = await settings.setDownloadDir(null);
                      if (!saved && context.mounted) {
                        AtsumeToast.show(context,
                            settings.saveWarning ?? '恢复默认目录失败',
                            tone: AtsumeToastTone.error);
                      }
                    },
                    child: const Text('恢复默认目录'),
                  ),
                ],
              ),
              const SizedBox(height: 18),
              Divider(color: colors.hairline, height: 1),
              const SizedBox(height: 18),
              Text('部署配置', style: textTheme.labelSmall),
              const SizedBox(height: 8),
              Text(
                '高级部署参数可在配置目录下的 atsume.yml 中覆盖，修改后重启应用生效。'
                '弹弹play 密钥与模型 API Key 不写入该文件。',
                style: textTheme.bodySmall?.copyWith(color: colors.muted),
              ),
              const SizedBox(height: 8),
              Container(
                width: double.infinity,
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 12,
                ),
                decoration: BoxDecoration(
                  color: colors.ground,
                  borderRadius: AtsumeRadii.md,
                  border: Border.all(color: colors.hairline),
                ),
                child: SelectableText(
                  _configDir,
                  style: textTheme.bodySmall?.copyWith(
                    fontFamily: AtsumeFonts.mono,
                    fontSize: 11.5,
                  ),
                ),
              ),
              const SizedBox(height: 8),
              Align(
                alignment: Alignment.centerLeft,
                child: TextButton(
                  onPressed: _openConfigDir,
                  child: const Text('打开配置目录'),
                ),
              ),
              const SizedBox(height: 18),
              Divider(color: colors.hairline, height: 1),
              const SizedBox(height: 18),
              Text('诊断与日志', style: textTheme.labelSmall),
              const SizedBox(height: 8),
              Text(
                '反馈问题前先复制诊断报告。报告只包含最近的应用日志和运行环境，'
                'Cookie、Token 和 API Key 会被替换掉。',
                style: textTheme.bodySmall?.copyWith(color: colors.muted),
              ),
              const SizedBox(height: 10),
              Wrap(
                spacing: 8,
                children: <Widget>[
                  OutlinedButton(
                    onPressed: _copyDiagnostics,
                    child: const Text('复制诊断报告'),
                  ),
                  TextButton(onPressed: _openLogs, child: const Text('打开日志目录')),
                ],
              ),
            ],
          ),
        ),
      ),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: const Text('关闭'),
        ),
      ],
    );
  }
}
