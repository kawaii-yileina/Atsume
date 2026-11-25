import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nexus_desktop/design/theme.dart';
import 'package:nexus_desktop/design/tokens.dart';
import 'package:nexus_desktop/features/catalog/controller/work_detail_controller.dart';
import 'package:nexus_desktop/features/catalog/model/work_models.dart';
import 'package:nexus_desktop/features/catalog/widgets/source_picker_dialog.dart';

import 'fake_catalog_repository.dart';

void main() {
  testWidgets('打开弹窗即探测，点某一集返回选择', (tester) async {
    final repository = FakeCatalogRepository(
      detail: sampleDetail(),
      probes: const <SourceProbe>[
        SourceProbe(
          stage: 'DISCOVERED',
          sourceName: 'AGE动漫',
          detailUrl: 'https://example.test/1',
        ),
        SourceProbe(
          stage: 'READY',
          sourceName: 'AGE动漫',
          workTitle: '葬送的芙莉莲',
          detailUrl: 'https://example.test/1',
          available: true,
          units: <WorkUnit>[
            WorkUnit(index: 1, title: '第 1 集', url: 'https://cdn.test/1.m3u8'),
            WorkUnit(index: 2, title: '第 2 集', url: 'https://cdn.test/2.m3u8'),
          ],
        ),
      ],
    );
    final controller = WorkDetailController(
      repository: repository,
      item: sampleWork(),
    );
    await controller.load();

    SourceSelection? picked;
    await tester.pumpWidget(
      MaterialApp(
        theme: buildNexusTheme(NexusPalette.light),
        home: Builder(
          builder: (context) => TextButton(
            onPressed: () async {
              picked = await showDialog<SourceSelection>(
                context: context,
                builder: (context) =>
                    SourcePickerDialog(controller: controller, title: '葬送的芙莉莲'),
              );
            },
            child: const Text('打开'),
          ),
        ),
      ),
    );

    await tester.tap(find.text('打开'));
    await tester.pumpAndSettle();

    expect(find.text('选择播放源'), findsOneWidget);
    expect(find.text('可播放'), findsOneWidget);
    // 来源自己的译名要显示出来，供用户确认是不是同一部作品。
    expect(find.text('葬送的芙莉莲'), findsWidgets);
    expect(find.text('2 条'), findsNothing);
    // 第一个可用来源自动展开。
    expect(find.text('第 2 集'), findsOneWidget);

    await tester.tap(find.text('第 2 集'));
    await tester.pumpAndSettle();

    expect(picked, isNotNull);
    expect(picked!.episodeIndex, 1);
    expect(picked!.source.sourceName, 'AGE动漫');
    controller.dispose();
  });

  testWidgets('来源需要人机验证时展示去验证并拉起浏览器', (tester) async {
    final repository = FakeCatalogRepository(
      detail: sampleDetail(),
      probes: const <SourceProbe>[
        SourceProbe(
          stage: 'FAILED',
          sourceName: 'AGE动漫',
          scriptName: 'age',
          detailUrl: 'https://example.test/detail/1',
          available: false,
          requiresVerification: true,
          verificationUrl: 'https://example.test/detail/1',
          verificationSource: 'age',
          message: '该来源需要人机验证，完成验证后可重新探测',
        ),
      ],
    );
    final controller = WorkDetailController(
      repository: repository,
      item: sampleWork(),
    );
    await controller.load();

    await tester.pumpWidget(
      MaterialApp(
        theme: buildNexusTheme(NexusPalette.light),
        home: Builder(
          builder: (context) => TextButton(
            onPressed: () => showDialog<SourceSelection>(
              context: context,
              builder: (context) =>
                  SourcePickerDialog(controller: controller, title: '葬送的芙莉莲'),
            ),
            child: const Text('打开'),
          ),
        ),
      ),
    );
    await tester.tap(find.text('打开'));
    await tester.pumpAndSettle();

    expect(find.text('需要验证'), findsOneWidget);
    expect(find.textContaining('完成人机验证'), findsWidgets);

    await tester.tap(find.text('去验证'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 300));

    expect(repository.startVerificationCalls, 1);
    expect(repository.lastVerificationSource, 'age');
    expect(repository.lastVerificationUrl, 'https://example.test/detail/1');
    expect(find.text('需要人机验证'), findsOneWidget);
    expect(find.textContaining('请在浏览器窗口'), findsOneWidget);

    await tester.tap(find.text('我已完成验证'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 300));
    await tester.pump(const Duration(milliseconds: 300));

    expect(find.text('需要人机验证'), findsNothing);
    controller.dispose();
  });

  testWidgets('没有可用来源时显示失败与说明', (tester) async {
    final repository = FakeCatalogRepository(
      detail: sampleDetail(),
      probes: const <SourceProbe>[
        SourceProbe(
          stage: 'FAILED',
          sourceName: 'GiriGiriLove',
          detailUrl: 'https://example.test/1',
          available: false,
          message: '站点返回 403',
        ),
      ],
    );
    final controller = WorkDetailController(
      repository: repository,
      item: sampleWork(),
    );
    await controller.load();

    await tester.pumpWidget(
      MaterialApp(
        theme: buildNexusTheme(NexusPalette.light),
        home: Builder(
          builder: (context) => TextButton(
            onPressed: () => showDialog<SourceSelection>(
              context: context,
              builder: (context) =>
                  SourcePickerDialog(controller: controller, title: '葬送的芙莉莲'),
            ),
            child: const Text('打开'),
          ),
        ),
      ),
    );
    await tester.tap(find.text('打开'));
    await tester.pumpAndSettle();

    expect(find.text('检索失败'), findsOneWidget);
    expect(find.text('站点返回 403'), findsOneWidget);
    expect(find.textContaining('没有可用来源'), findsOneWidget);
    controller.dispose();
  });
}
