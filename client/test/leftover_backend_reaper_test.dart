import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:path/path.dart' as p;
import 'package:atsume/core/backend/leftover_backend_reaper.dart';

/// 启动前必须清理上一次遗留的后端，否则会同时存在两个 Java 进程。
void main() {
  test('用实例文件里的关闭密钥请遗留后端退出，并删除文件', () async {
    final dir = await Directory.systemTemp.createTemp('atsume-reaper-test');
    addTearDown(() => dir.delete(recursive: true));

    String? receivedKey;
    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    final subscription = server.listen((request) async {
      receivedKey = request.headers.value(
        LeftoverBackendReaper.shutdownKeyHeader,
      );
      request.response.statusCode = HttpStatus.ok;
      await request.response.close();
      // 模拟真实后端关闭：响应写完后释放监听端口。
      await server.close(force: true);
    });
    addTearDown(subscription.cancel);

    final instanceFile = File(
      p.join(dir.path, LeftoverBackendReaper.instanceFileName),
    );
    await instanceFile.writeAsString(
      jsonEncode(<String, Object>{
        'pid': 12345,
        'port': server.port,
        'shutdownKey': 'key-from-previous-run',
      }),
    );

    final notes = <String>[];
    await LeftoverBackendReaper(dataDir: dir.path, onNote: notes.add).reap();

    expect(receivedKey, 'key-from-previous-run');
    expect(await instanceFile.exists(), isFalse);
    expect(notes.any((note) => note.contains('已请求遗留后端退出')), isTrue);
  });

  test('实例文件损坏时删除文件，不阻止启动', () async {
    final dir = await Directory.systemTemp.createTemp('atsume-reaper-test');
    addTearDown(() => dir.delete(recursive: true));

    final instanceFile = File(
      p.join(dir.path, LeftoverBackendReaper.instanceFileName),
    );
    await instanceFile.writeAsString('{ 不是合法 JSON');

    final notes = <String>[];
    await LeftoverBackendReaper(dataDir: dir.path, onNote: notes.add).reap();

    expect(await instanceFile.exists(), isFalse);
    expect(notes.any((note) => note.contains('读取后端实例信息失败')), isTrue);
  });

  test('没有实例文件时不做任何请求', () async {
    final dir = await Directory.systemTemp.createTemp('atsume-reaper-test');
    addTearDown(() => dir.delete(recursive: true));

    final notes = <String>[];
    await LeftoverBackendReaper(dataDir: dir.path, onNote: notes.add).reap();

    expect(notes, isEmpty);
  });

  test('旧后端拒绝关闭密钥时按过期记录处理，允许启动', () async {
    final dir = await Directory.systemTemp.createTemp('atsume-reaper-test');
    addTearDown(() => dir.delete(recursive: true));

    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    addTearDown(() => server.close(force: true));
    server.listen((request) async {
      request.response.statusCode = HttpStatus.forbidden;
      await request.response.close();
    });

    final instanceFile = File(
      p.join(dir.path, LeftoverBackendReaper.instanceFileName),
    );
    await instanceFile.writeAsString(
      jsonEncode(<String, Object>{
        'pid': 1,
        'port': server.port,
        'shutdownKey': 'stale-key',
      }),
    );

    final problem = await LeftoverBackendReaper(
      dataDir: dir.path,
      releaseTimeout: const Duration(milliseconds: 200),
    ).reap();

    expect(problem, isNull);
    expect(await instanceFile.exists(), isFalse);
  });

  test('旧后端确认收到关闭请求但端口未释放时中止启动', () async {
    final dir = await Directory.systemTemp.createTemp('atsume-reaper-test');
    addTearDown(() => dir.delete(recursive: true));

    final server = await HttpServer.bind(InternetAddress.loopbackIPv4, 0);
    addTearDown(() => server.close(force: true));
    server.listen((request) async {
      request.response.statusCode = HttpStatus.ok;
      await request.response.close();
    });

    final instanceFile = File(
      p.join(dir.path, LeftoverBackendReaper.instanceFileName),
    );
    await instanceFile.writeAsString(
      jsonEncode(<String, Object>{
        'pid': 1,
        'port': server.port,
        'shutdownKey': 'key',
      }),
    );

    final problem = await LeftoverBackendReaper(
      dataDir: dir.path,
      releaseTimeout: const Duration(milliseconds: 200),
    ).reap();

    expect(problem, isNotNull);
    // 保留实例文件，下一次启动仍然能尝试关闭这个遗留进程。
    expect(await instanceFile.exists(), isTrue);
  });
}
