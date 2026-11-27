import 'dart:io';

import 'package:flutter/painting.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:atsume/core/network/system_proxy.dart';
import 'package:atsume/core/player/player_engine.dart';
import 'package:atsume/core/settings/app_settings.dart';

void main() {
  // 设置控制器会调整 Flutter 图片缓存上限，需要先初始化测试绑定。
  TestWidgetsFlutterBinding.ensureInitialized();
  late Directory dataDir;

  setUp(() async {
    dataDir = await Directory('${Directory.current.path}/build/test-settings')
        .create(recursive: true);
  });

  tearDown(() async {
    HttpOverrides.global = null;
    if (await dataDir.exists()) {
      await dataDir.delete(recursive: true);
    }
  });

  test('自定义下载目录会写入 settings.json 并在下次启动读回', () async {
    final controller = AppSettingsController(dataDir: dataDir.path);
    await controller.load();
    expect(controller.downloadDirReady, isFalse);

    final custom = '${dataDir.path}/custom';
    await controller.setDownloadDir(custom);

    expect(controller.hasCustomDownloadDir, isTrue);
    expect(controller.downloadDirConfirmed, isTrue);

    final reloaded = AppSettingsController(dataDir: dataDir.path);
    await reloaded.load();
    expect(reloaded.downloadDir, custom);
    expect(reloaded.downloadDirReady, isTrue);
  });

  test('确认默认目录后持久化，后续下载不再重复提醒', () async {
    final controller = AppSettingsController(dataDir: dataDir.path);
    await controller.load();

    await controller.confirmDefaultDownloadDir();

    expect(controller.hasCustomDownloadDir, isFalse);
    expect(controller.downloadDirReady, isTrue);

    final reloaded = AppSettingsController(dataDir: dataDir.path);
    await reloaded.load();
    expect(reloaded.downloadDirReady, isTrue);
    expect(reloaded.downloadDir, reloaded.defaultDownloadDir);
  });

  test('恢复默认会清掉已确认标记，下一次下载重新提醒', () async {
    final controller = AppSettingsController(dataDir: dataDir.path);
    await controller.load();
    await controller.confirmDefaultDownloadDir();

    await controller.setDownloadDir(null);

    expect(controller.downloadDirConfirmed, isFalse);
    expect(controller.downloadDirReady, isFalse);
  });

  test('设置文件损坏时回到默认值，不影响启动', () async {
    await File('${dataDir.path}/settings.json').writeAsString('{损坏');
    final controller = AppSettingsController(dataDir: dataDir.path);

    await controller.load();

    expect(controller.loaded, isTrue);
    expect(controller.hasCustomDownloadDir, isFalse);
    expect(controller.downloadDir, controller.defaultDownloadDir);
    expect(controller.proxyMode.value, 'system');
  });

  test('设置文件字段类型被改坏时回到默认值并给出提示', () async {
    await File('${dataDir.path}/settings.json').writeAsString(
      '{"proxyMode":1,"proxyPort":"abc","lowMemoryMode":"yes"}',
    );
    final controller = AppSettingsController(dataDir: dataDir.path);

    await controller.load();

    expect(controller.loaded, isTrue);
    expect(controller.proxyMode, ProxyMode.system);
    expect(controller.proxyPort, 7890);
    expect(controller.lowMemoryMode, isFalse);
    expect(controller.loadWarning, isNull);
  });

  test('设置文件损坏时回落默认值并提示用户', () async {
    await File('${dataDir.path}/settings.json').writeAsString('{损坏');
    final controller = AppSettingsController(dataDir: dataDir.path);

    await controller.load();

    expect(controller.loadWarning, isNotNull);
    expect(controller.proxyMode, ProxyMode.system);
  });

  test('代理模式写入设置并转换成后端环境变量', () async {
    final controller = AppSettingsController(dataDir: dataDir.path);
    await controller.load();

    await controller.updateProxy(
      mode: ProxyMode.manual,
      host: '127.0.0.1',
      port: 1080,
    );

    expect(controller.proxyMode, ProxyMode.manual);
    expect(controller.networkEnvironment['ATSUME_SCRIPT_PROXY_MODE'], 'manual');
    expect(
      controller.networkEnvironment['ATSUME_SCRIPT_PROXY_HOST'],
      '127.0.0.1',
    );
    expect(controller.networkEnvironment['ATSUME_SCRIPT_PROXY_PORT'], '1080');

    final reloaded = AppSettingsController(dataDir: dataDir.path);
    await reloaded.load();
    expect(reloaded.proxyMode, ProxyMode.manual);
    expect(reloaded.proxyHost, '127.0.0.1');
    expect(reloaded.proxyPort, 1080);

    await reloaded.updateProxy(mode: ProxyMode.direct);
    expect(reloaded.networkEnvironment, <String, String>{
      'ATSUME_SCRIPT_PROXY_MODE': 'direct',
      'ATSUME_BANGUMI_MIRROR': '',
    });
  });

  test('Bangumi 镜像地址写入设置并转换成后端环境变量', () async {
    final controller = AppSettingsController(dataDir: dataDir.path);
    await controller.load();

    await controller.updateBangumiMirror('  https://api.bangumi.lat  ');

    expect(controller.bangumiMirror, 'https://api.bangumi.lat');
    expect(
      controller.networkEnvironment['ATSUME_BANGUMI_MIRROR'],
      'https://api.bangumi.lat',
    );

    final reloaded = AppSettingsController(dataDir: dataDir.path);
    await reloaded.load();
    expect(reloaded.bangumiMirror, 'https://api.bangumi.lat');
  });

  test('超分默认档位与风格会持久化', () async {
    final controller = AppSettingsController(dataDir: dataDir.path);
    await controller.load();
    expect(controller.defaultShaderQuality, ShaderQuality.balanced);
    expect(controller.autoShaderStyle, isTrue);

    await controller.updateShaderPreferences(
      quality: ShaderQuality.high,
      autoStyle: false,
      style: ShaderStyle.liveAction,
    );

    final reloaded = AppSettingsController(dataDir: dataDir.path);
    await reloaded.load();
    expect(reloaded.defaultShaderQuality, ShaderQuality.high);
    expect(reloaded.autoShaderStyle, isFalse);
    expect(reloaded.forcedShaderStyle, ShaderStyle.liveAction);
  });

  test('低内存模式默认关闭，开启后会持久化', () async {
    final controller = AppSettingsController(dataDir: dataDir.path);
    await controller.load();
    expect(controller.lowMemoryMode, isFalse);

    await controller.updateLowMemoryMode(true);

    final reloaded = AppSettingsController(dataDir: dataDir.path);
    await reloaded.load();
    expect(reloaded.lowMemoryMode, isTrue);
    // 低内存模式下图片内存缓存收紧到 64MB，避免封面解码后长期占用。
    expect(
      PaintingBinding.instance.imageCache.maximumSizeBytes,
      64 * 1024 * 1024,
    );
  });
}
