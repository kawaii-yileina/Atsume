import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nexus_desktop/design/theme.dart';
import 'package:nexus_desktop/design/tokens.dart';
import 'package:nexus_desktop/features/shared/filter_rail.dart';
import 'package:nexus_desktop/features/shared/nexus_cover.dart';
import 'package:nexus_desktop/features/shared/nexus_pager.dart';
import 'package:nexus_desktop/core/image/nexus_image.dart';

/// 包一层站点主题，保证组件读到 NexusColors 扩展。
Widget _host(Widget child) {
  return MaterialApp(
    theme: buildNexusTheme(NexusPalette.light),
    home: Scaffold(body: Center(child: child)),
  );
}

void main() {
  group('NexusPager', () {
    testWidgets('显示当前页，并回调上一页/下一页', (tester) async {
      var previous = 0;
      var next = 0;

      await tester.pumpWidget(
        _host(
          NexusPager(
            current: 3,
            hasPrevious: true,
            hasNext: true,
            onPrevious: () => previous++,
            onNext: () => next++,
          ),
        ),
      );

      expect(find.text('第 3 页'), findsOneWidget);

      await tester.tap(find.text('← 上一页'));
      await tester.tap(find.text('下一页 →'));

      expect(previous, 1);
      expect(next, 1);
    });

    testWidgets('没有上一页时按钮禁用，点击不触发回调', (tester) async {
      var previous = 0;

      await tester.pumpWidget(
        _host(
          NexusPager(
            current: 1,
            hasPrevious: false,
            hasNext: true,
            onPrevious: () => previous++,
            onNext: () {},
          ),
        ),
      );

      final button = tester.widget<TextButton>(
        find.widgetWithText(TextButton, '← 上一页'),
      );
      expect(button.onPressed, isNull);

      await tester.tap(find.text('← 上一页'));
      expect(previous, 0);
    });
  });

  group('NexusFilterRail', () {
    testWidgets('渲染类型与来源，选中状态跟随参数', (tester) async {
      String? selected;

      await tester.pumpWidget(
        _host(
          NexusFilterRail(
            width: 176,
            typeChoices: <FilterRailChoice>[
              FilterRailChoice(label: '番剧', selected: true, onTap: () {}),
              FilterRailChoice(label: '影视', selected: false, onTap: () {}),
            ],
            sources: const <FilterRailSource>[
              FilterRailSource(name: 'a', displayName: '来源甲'),
              FilterRailSource(name: 'b', displayName: '来源乙'),
            ],
            selectedSource: 'b',
            sourcesLoading: false,
            onSourceChanged: (value) => selected = value,
          ),
        ),
      );

      expect(find.text('类型'), findsOneWidget);
      expect(find.text('来源'), findsOneWidget);
      expect(find.text('番剧'), findsOneWidget);
      expect(find.text('影视'), findsOneWidget);
      expect(find.text('全部来源'), findsOneWidget);
      expect(find.text('来源甲'), findsOneWidget);
      expect(find.text('来源乙'), findsOneWidget);

      await tester.tap(find.text('来源甲'));
      expect(selected, 'a');
    });

    testWidgets('来源加载失败时显示重试，点击回调重试', (tester) async {
      var retried = 0;

      await tester.pumpWidget(
        _host(
          NexusFilterRail(
            width: 168,
            typeChoices: const <FilterRailChoice>[],
            sources: const <FilterRailSource>[],
            selectedSource: null,
            sourcesLoading: false,
            sourcesError: '网络错误',
            onRetrySources: () => retried++,
            onSourceChanged: (_) {},
          ),
        ),
      );

      expect(find.text('来源读取失败'), findsOneWidget);
      await tester.tap(find.text('重试'));
      expect(retried, 1);
    });

    testWidgets('来源加载中不显示空状态', (tester) async {
      await tester.pumpWidget(
        _host(
          NexusFilterRail(
            width: 176,
            typeChoices: const <FilterRailChoice>[],
            sources: const <FilterRailSource>[],
            selectedSource: null,
            sourcesLoading: true,
            onSourceChanged: (_) {},
          ),
        ),
      );

      expect(find.text('读取中…'), findsOneWidget);
      expect(find.text('暂无可用来源'), findsNothing);
    });
  });

  group('NexusCover', () {
    testWidgets('地址为空时使用 emptyWidget', (tester) async {
      await tester.pumpWidget(
        _host(
          const NexusCover(
            url: '',
            placeholder: Text('占位'),
            emptyWidget: Text('空封面'),
          ),
        ),
      );

      expect(find.text('空封面'), findsOneWidget);
      expect(find.text('占位'), findsNothing);
    });

    testWidgets('地址非空时交给 NexusImage 处理加载与失败', (tester) async {
      await tester.pumpWidget(
        _host(
          const NexusCover(
            url: 'https://example.com/cover.jpg',
            placeholder: Text('占位'),
          ),
        ),
      );

      expect(find.byType(NexusImage), findsOneWidget);
    });

    testWidgets('不可用兜底显示说明性图标', (tester) async {
      await tester.pumpWidget(_host(const NexusCoverUnavailable()));

      expect(find.byIcon(Icons.image_not_supported_outlined), findsOneWidget);
    });
  });
}
