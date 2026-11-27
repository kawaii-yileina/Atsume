import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';

class GalleryDownloadProgressDialog extends StatelessWidget {
  const GalleryDownloadProgressDialog({
    super.key,
    required this.progress,
    this.onCancel,
  });

  final ValueNotifier<({int done, int total})> progress;

  /// 请求取消；为 null 时不显示取消按钮。
  final VoidCallback? onCancel;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return AlertDialog(
      backgroundColor: colors.panel,
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
      title: Text('正在下载', style: textTheme.titleMedium),
      content: ValueListenableBuilder<({int done, int total})>(
        valueListenable: progress,
        builder: (context, value, _) {
          final ratio = value.total == 0 ? 0.0 : value.done / value.total;
          return SizedBox(
            width: 360,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                ClipRRect(
                  borderRadius: AtsumeRadii.pill,
                  child: LinearProgressIndicator(
                    value: ratio,
                    minHeight: 6,
                    backgroundColor: colors.hairline,
                  ),
                ),
                const SizedBox(height: 10),
                Text(
                  '${value.done} / ${value.total}',
                  style: textTheme.bodySmall,
                ),
              ],
            ),
          );
        },
      ),
      actions: <Widget>[
        if (onCancel != null)
          TextButton(
            onPressed: onCancel,
            child: const Text('取消'),
          ),
      ],
    );
  }
}
