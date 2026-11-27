import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:atsume/design/atsume_toast.dart';

/// 全局浮层提示：必须盖在对话框之上，并且会自己消失。
void main() {
  Future<void> pumpHost(WidgetTester tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: Builder(
            builder: (context) => Center(
              child: TextButton(
                onPressed: () => showDialog<void>(
                  context: context,
                  builder: (context) => AlertDialog(
                    content: Builder(
                      builder: (context) => TextButton(
                        onPressed: () => AtsumeToast.show(context, '镜像地址已保存'),
                        child: const Text('保存'),
                      ),
                    ),
                  ),
                ),
                child: const Text('打开设置'),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('打开设置'));
    await tester.pumpAndSettle();
  }

  testWidgets('对话框里弹出的提示可见，并在停留结束后消失', (tester) async {
    await pumpHost(tester);

    await tester.tap(find.text('保存'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 200));

    expect(find.text('镜像地址已保存'), findsOneWidget);
    // 提示出现时对话框仍然保持打开，说明它不是挤在页面层的 SnackBar。
    expect(find.byType(AlertDialog), findsOneWidget);

    await tester.pump(const Duration(seconds: 3));
    await tester.pump(const Duration(milliseconds: 300));
    await tester.pump();

    expect(find.text('镜像地址已保存'), findsNothing);
  });

  testWidgets('新提示替换旧提示，不会叠成一列', (tester) async {
    await pumpHost(tester);

    await tester.tap(find.text('保存'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 200));

    await tester.tap(find.text('保存'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 200));

    expect(find.text('镜像地址已保存'), findsOneWidget);
  });
}
