import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../../../core/image/atsume_image.dart';
import '../../../../core/platform/external_links.dart';
import '../../../../design/tokens.dart';
import '../../model/work_models.dart';

class WorkDetailCharacterCard extends StatefulWidget {
  const WorkDetailCharacterCard({
    super.key,
    required this.character,
    required this.imageProxyUrl,
  });

  final AnimeCharacter character;
  final String Function(String) imageProxyUrl;

  @override
  State<WorkDetailCharacterCard> createState() => _CharacterCardState();
}

class _CharacterCardState extends State<WorkDetailCharacterCard> {
  bool _hovered = false;

  Future<void> _open() async {
    final opened = await openExternalUrl(
      'https://bgm.tv/character/${widget.character.id}',
    );
    if (!mounted || opened) {
      return;
    }
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('无法打开链接，请检查网络或稍后重试。'), width: 360),
    );
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final character = widget.character;
    final avatarUrl = widget.imageProxyUrl(character.avatarUrl);
    final fallback = Container(
      color: colors.panel,
      alignment: Alignment.center,
      child: Text(
        character.name.characters.isEmpty
            ? '?'
            : character.name.characters.first,
        style: textTheme.displaySmall?.copyWith(fontSize: 24),
      ),
    );

    return MouseRegion(
      cursor: SystemMouseCursors.click,
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: Semantics(
        button: true,
        label: '打开 ${character.name} 的 Bangumi 角色页',
        child: InkWell(
          onTap: () => unawaited(_open()),
          borderRadius: AtsumeRadii.md,
          child: AnimatedContainer(
            duration: AtsumeDurations.fast,
            width: 158,
            padding: const EdgeInsets.fromLTRB(12, 14, 12, 12),
            decoration: BoxDecoration(
              color: _hovered ? colors.panel : Colors.transparent,
              borderRadius: AtsumeRadii.md,
              border: Border.all(
                color: _hovered ? colors.strong : Colors.transparent,
              ),
            ),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                ClipRRect(
                  borderRadius: BorderRadius.circular(12),
                  child: SizedBox(
                    width: 92,
                    height: 92,
                    child: avatarUrl.isEmpty
                        ? fallback
                        : AtsumeImage(
                            avatarUrl,
                            placeholder: fallback,
                            errorWidget: fallback,
                          ),
                  ),
                ),
                const SizedBox(height: 10),
                Text(
                  character.name,
                  maxLines: 2,
                  textAlign: TextAlign.center,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.labelMedium?.copyWith(
                    fontSize: 12,
                    color: colors.ink,
                  ),
                ),
                if (character.relation.isNotEmpty) ...<Widget>[
                  const SizedBox(height: 3),
                  Text(
                    character.relation,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: textTheme.labelSmall?.copyWith(
                      fontSize: 10,
                      color: colors.muted,
                    ),
                  ),
                ],
                if (character.actorName.isNotEmpty) ...<Widget>[
                  const SizedBox(height: 5),
                  Text(
                    'CV ${character.actorName}',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    textAlign: TextAlign.center,
                    style: textTheme.labelSmall?.copyWith(
                      fontSize: 10,
                      color: colors.muted,
                    ),
                  ),
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }
}
