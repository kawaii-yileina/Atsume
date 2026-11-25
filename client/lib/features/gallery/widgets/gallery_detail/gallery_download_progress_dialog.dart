import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';

class GalleryDownloadProgressDialog extends StatelessWidget {
  const GalleryDownloadProgressDialog({super.key, required this.progress});

  final ValueNotifier<({int done, int total})> progress;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return AlertDialog(
      backgroundColor: colors.panel,
      shape: const RoundedRectangleBorder(borderRadius: NexusRadii.lg),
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
                  borderRadius: NexusRadii.pill,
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
    );
  }
}
