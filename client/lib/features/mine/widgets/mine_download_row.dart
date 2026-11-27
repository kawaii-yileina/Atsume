import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../model/mine_models.dart';
import 'mine_formatters.dart';

class MineDownloadRow extends StatefulWidget {
  const MineDownloadRow({
    super.key,
    required this.folder,
    required this.onOpen,
  });

  final DownloadFolderEntry folder;
  final VoidCallback onOpen;

  @override
  State<MineDownloadRow> createState() => _DownloadRowState();
}

class _DownloadRowState extends State<MineDownloadRow> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final folder = widget.folder;
    final meta = <String>[
      '${folder.fileCount} 个文件',
      formatBytes(folder.totalBytes),
      if (folder.modifiedAt != null) '更新于 ${formatDate(folder.modifiedAt!)}',
    ];

    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: widget.onOpen,
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 12, horizontal: 4),
          decoration: BoxDecoration(
            border: Border(bottom: BorderSide(color: colors.hairline)),
          ),
          child: Row(
            children: <Widget>[
              Container(
                width: 40,
                height: 40,
                decoration: BoxDecoration(
                  color: colors.panel,
                  border: Border.all(color: colors.hairline),
                  borderRadius: AtsumeRadii.sm,
                ),
                alignment: Alignment.center,
                child: Icon(
                  Icons.folder_outlined,
                  size: 20,
                  color: _hovered ? colors.accent : colors.muted,
                ),
              ),
              const SizedBox(width: 14),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      folder.name,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.bodyMedium?.copyWith(
                        fontSize: 14,
                        color: _hovered ? colors.accent : colors.ink,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      meta.join(' · '),
                      style: textTheme.labelMedium?.copyWith(
                        fontSize: 11,
                        color: colors.muted,
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 16),
              Icon(Icons.open_in_new, size: 15, color: colors.muted),
            ],
          ),
        ),
      ),
    );
  }
}
