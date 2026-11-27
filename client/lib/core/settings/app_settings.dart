import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/painting.dart';
import 'package:flutter_riverpod/legacy.dart';
import 'package:path/path.dart' as p;

import '../backend/backend_paths.dart';
import '../network/system_proxy.dart';
import '../player/player_engine.dart';

/// 本地应用设置。
///
/// 目前只有下载目录，但读写方式按可扩展的 JSON 文件设计；
/// 设置文件与数据库一起放在应用数据目录，不写源码目录。
class AppSettingsController extends ChangeNotifier {
  AppSettingsController({required this.dataDir});

  final String dataDir;

  final Completer<void> _readyCompleter = Completer<void>();
  String? _downloadDir;
  bool _downloadDirConfirmed = false;
  ProxyMode _proxyMode = ProxyMode.system;
  String _proxyHost = '';
  int _proxyPort = 7890;
  String _bangumiMirror = '';
  ShaderQuality _defaultShaderQuality = ShaderQuality.balanced;
  bool _autoShaderStyle = true;
  ShaderStyle _forcedShaderStyle = ShaderStyle.anime;
  bool _lowMemoryMode = false;
  bool _loaded = false;

  /// 设置文件损坏并回落到默认值时的提示，由启动界面展示一次。
  String? _loadWarning;

  /// 最近一次保存设置失败的原因；成功后清空。
  String? _saveWarning;

  String? get loadWarning => _loadWarning;

  String? get saveWarning => _saveWarning;

  bool get loaded => _loaded;

  /// 首次读取设置文件完成；下载前等待它，避免把已有自定义目录误判为未设置。
  Future<void> get ready => _readyCompleter.future;

  bool get hasCustomDownloadDir =>
      _downloadDir != null && _downloadDir!.trim().isNotEmpty;

  /// 用户是否已经确认接受默认目录，避免每次下载都重复弹提醒。
  bool get downloadDirConfirmed => _downloadDirConfirmed;

  bool get downloadDirReady => hasCustomDownloadDir || _downloadDirConfirmed;

  String get defaultDownloadDir {
    final userProfile = Platform.environment['USERPROFILE'];
    if (userProfile == null || userProfile.trim().isEmpty) {
      return p.join(dataDir, 'downloads');
    }
    return p.join(userProfile, 'Downloads', 'Atsume');
  }

  String get downloadDir =>
      hasCustomDownloadDir ? _downloadDir! : defaultDownloadDir;

  ProxyMode get proxyMode => _proxyMode;

  String get proxyHost => _proxyHost;

  int get proxyPort => _proxyPort;

  /// Bangumi 镜像地址；空串表示使用官方域名。
  String get bangumiMirror => _bangumiMirror;

  /// 新打开播放器时使用的默认超分档位。
  ShaderQuality get defaultShaderQuality => _defaultShaderQuality;

  /// 是否按片种自动选择动漫/真人风格。
  bool get autoShaderStyle => _autoShaderStyle;

  /// 关闭自动风格时使用的固定风格。
  ShaderStyle get forcedShaderStyle => _forcedShaderStyle;

  /// 低内存模式：限制图片内存缓存，并在切换页签后释放离开的页面。
  ///
  /// 默认关闭。开启后切换页签会重新构建页面（有快照/磁盘缓存，恢复仍然很快），
  /// 适合内存较小的机器。
  bool get lowMemoryMode => _lowMemoryMode;

  /// 启动后端时使用的网络参数。
  ///
  /// 后端配置前缀是 `atsume.script` 与 `atsume.bangumi`，Spring 的环境变量绑定
  /// 要求 `ATSUME_SCRIPT_PROXY_MODE` 这种带前缀的名字；写成 `SCRIPT_PROXY_MODE`
  /// 会被静默忽略，表现为设置里选了手动代理、后端仍然跟随系统。
  Map<String, String> get networkEnvironment => <String, String>{
    'ATSUME_SCRIPT_PROXY_MODE': _proxyMode.value,
    if (_proxyMode == ProxyMode.manual) ...<String, String>{
      'ATSUME_SCRIPT_PROXY_HOST': _proxyHost,
      'ATSUME_SCRIPT_PROXY_PORT': '$_proxyPort',
    },
    'ATSUME_BANGUMI_MIRROR': _bangumiMirror,
  };

  Future<void> load() async {
    if (_loaded) {
      return;
    }
    try {
      final file = File(_settingsPath);
      if (await file.exists()) {
        final decoded = jsonDecode(await file.readAsString());
        if (decoded is Map<String, dynamic>) {
          final value = decoded['downloadDir'];
          if (value is String && value.trim().isNotEmpty) {
            _downloadDir = value.trim();
          }
          _downloadDirConfirmed =
              decoded['downloadDirConfirmed'] == true || hasCustomDownloadDir;
          final proxyMode = decoded['proxyMode'];
          _proxyMode = ProxyMode.fromValue(proxyMode is String ? proxyMode : null);
          final proxyHost = decoded['proxyHost'];
          if (proxyHost is String && proxyHost.trim().isNotEmpty) {
            _proxyHost = proxyHost.trim();
          }
          final proxyPort = decoded['proxyPort'];
          if (proxyPort is num && proxyPort > 0 && proxyPort < 65536) {
            _proxyPort = proxyPort.toInt();
          }
          final mirror = decoded['bangumiMirror'];
          if (mirror is String) {
            _bangumiMirror = mirror.trim();
          }
          _defaultShaderQuality = _qualityFrom(decoded['defaultShaderQuality']);
          _autoShaderStyle = decoded['autoShaderStyle'] != false;
          _forcedShaderStyle = _styleFrom(decoded['forcedShaderStyle']);
          _lowMemoryMode = decoded['lowMemoryMode'] == true;
        }
      }
    } catch (error) {
      // 设置是辅助数据：被手工改坏、磁盘读失败都不能让窗口白屏。
      // 全部回落到默认值，并留下可见提示，用户至少知道配置被重置了。
      _resetToDefaults();
      _loadWarning = '设置文件损坏或无法读取，已恢复默认设置。';
      debugPrint('应用设置读取失败，已恢复默认值：$error');
    } finally {
      _loaded = true;
      _applyImageCacheLimits();
      notifyListeners();
      await applyProxySettings(
        mode: _proxyMode,
        host: _proxyHost,
        port: _proxyPort,
      );
      if (!_readyCompleter.isCompleted) {
        _readyCompleter.complete();
      }
    }
  }

  /// 读取失败时清掉可能只赋值了一半的字段。
  void _resetToDefaults() {
    _downloadDir = null;
    _downloadDirConfirmed = false;
    _proxyMode = ProxyMode.system;
    _proxyHost = '';
    _proxyPort = 7890;
    _bangumiMirror = '';
    _defaultShaderQuality = ShaderQuality.balanced;
    _autoShaderStyle = true;
    _forcedShaderStyle = ShaderStyle.anime;
    _lowMemoryMode = false;
  }

  Future<bool> setDownloadDir(String? path) async {
    final value = path?.trim();
    _downloadDir = value == null || value.isEmpty ? null : value;
    // 明确选了目录就视为已确认；恢复默认时重新提醒一次。
    _downloadDirConfirmed = _downloadDir != null;
    notifyListeners();
    return _save();
  }

  /// 用户选择“使用默认目录”后记住，后续下载不再重复弹窗。
  Future<bool> confirmDefaultDownloadDir() async {
    _downloadDir = null;
    _downloadDirConfirmed = true;
    notifyListeners();
    return _save();
  }

  /// 保存代理模式；Dart 侧立即生效，后端参数在下次启动时生效。
  Future<bool> updateProxy({
    required ProxyMode mode,
    String host = '',
    int port = 0,
  }) async {
    _proxyMode = mode;
    if (mode == ProxyMode.manual) {
      _proxyHost = host.trim();
      _proxyPort = port;
    }
    notifyListeners();
    await applyProxySettings(
      mode: _proxyMode,
      host: _proxyHost,
      port: _proxyPort,
    );
    return _save();
  }

  /// 保存 Bangumi 镜像地址；后端参数在下次启动时生效。
  Future<bool> updateBangumiMirror(String mirror) async {
    _bangumiMirror = mirror.trim();
    notifyListeners();
    return _save();
  }

  /// 保存默认超分偏好；只影响之后打开的播放器，当前播放不受影响。
  Future<bool> updateShaderPreferences({
    required ShaderQuality quality,
    required bool autoStyle,
    required ShaderStyle style,
  }) async {
    _defaultShaderQuality = quality;
    _autoShaderStyle = autoStyle;
    _forcedShaderStyle = style;
    notifyListeners();
    return _save();
  }

  /// 保存低内存模式；图片缓存上限立即生效，页签释放从下一次切换开始。
  Future<bool> updateLowMemoryMode(bool enabled) async {
    if (_lowMemoryMode == enabled) {
      return true;
    }
    _lowMemoryMode = enabled;
    _applyImageCacheLimits();
    notifyListeners();
    return _save();
  }

  /// 按内存模式设置 Flutter 图片内存缓存上限。
  ///
  /// 普通模式保留 Flutter 默认值（1000 张 / 100MB）；
  /// 低内存模式收紧到 200 张 / 64MB，减少封面解码后长期占用的内存。
  void _applyImageCacheLimits() {
    try {
      final cache = PaintingBinding.instance.imageCache;
      if (_lowMemoryMode) {
        cache.maximumSize = 200;
        cache.maximumSizeBytes = 64 * 1024 * 1024;
      } else {
        cache.maximumSize = 1000;
        cache.maximumSizeBytes = 100 * 1024 * 1024;
      }
    } catch (error) {
      // 单元测试等没有绑定初始化的场景跳过即可，不影响设置本身。
      debugPrint('应用图片缓存上限失败：$error');
    }
  }

  static ShaderQuality _qualityFrom(Object? value) {
    final name = value is String ? value : '';
    return ShaderQuality.values.firstWhere(
      (quality) => quality.name == name,
      orElse: () => ShaderQuality.balanced,
    );
  }

  static ShaderStyle _styleFrom(Object? value) {
    final name = value is String ? value : '';
    return ShaderStyle.values.firstWhere(
      (style) => style.name == name && style != ShaderStyle.auto,
      orElse: () => ShaderStyle.anime,
    );
  }

  Future<bool> _save() async {
    final file = File(_settingsPath);
    // 先写临时文件再改名：写到一半崩溃或断电时，原设置文件仍然完整。
    final temp = File('${file.path}.tmp');
    try {
      await file.parent.create(recursive: true);
      await temp.writeAsString(
        jsonEncode(<String, Object?>{
          'downloadDir': _downloadDir,
          'downloadDirConfirmed': _downloadDirConfirmed,
          'proxyMode': _proxyMode.value,
          'proxyHost': _proxyHost,
          'proxyPort': _proxyPort,
          'bangumiMirror': _bangumiMirror,
          'defaultShaderQuality': _defaultShaderQuality.name,
          'autoShaderStyle': _autoShaderStyle,
          'forcedShaderStyle': _forcedShaderStyle.name,
          'lowMemoryMode': _lowMemoryMode,
        }),
        flush: true,
      );
      await temp.rename(file.path);
      if (_saveWarning != null) {
        _saveWarning = null;
        notifyListeners();
      }
      return true;
    } on Object catch (error) {
      // 磁盘满、只读目录、杀毒软件锁住临时文件都可能失败。
      // 必须把失败暴露给界面：不能出现“界面显示已保存、重启后恢复旧值”。
      _saveWarning = '设置保存失败，重启后可能恢复为旧值：$error';
      debugPrint(_saveWarning);
      notifyListeners();
      try {
        if (await temp.exists()) {
          await temp.delete();
        }
      } on Object {
        // 临时文件清理失败无关紧要，下次写入会覆盖。
      }
      return false;
    }
  }

  String get _settingsPath => p.join(dataDir, 'settings.json');
}

final ChangeNotifierProvider<AppSettingsController> appSettingsProvider =
    ChangeNotifierProvider<AppSettingsController>((ref) {
      final dataDir = BackendPaths.resolve().dataDir;
      return AppSettingsController(dataDir: dataDir)..load();
    });
