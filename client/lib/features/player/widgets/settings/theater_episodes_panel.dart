import 'package:material_ui/material_ui.dart';

import '../../../../design/tokens.dart';
import '../../controller/playback_controller.dart';
import 'theater_panel_common.dart';

/// 选集面板：5 列，已看集用弱化文字，当前集反色。
class TheaterEpisodesPanel extends StatelessWidget {
  const TheaterEpisodesPanel({
    super.key,
    required this.playback,
    required this.onClose,
  });

  final PlaybackController playback;
  final VoidCallback onClose;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final episodes = playback.session.episodes;
    final watched = episodes.where((episode) => episode.watched).length;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        TheaterPanelHeader(title: '选集', onClose: onClose),
        Expanded(
          child: SingleChildScrollView(
            padding: const EdgeInsets.fromLTRB(22, 18, 22, 28),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  '共 ${episodes.length} 集 · 已看 $watched 集',
                  style: textTheme.labelSmall,
                ),
                const SizedBox(height: 14),
                LayoutBuilder(
                  builder: (context, constraints) {
                    const spacing = 6.0;
                    const columns = 5;
                    final itemWidth =
                        (constraints.maxWidth - spacing * (columns - 1)) /
                        columns;
                    return Wrap(
                      spacing: spacing,
                      runSpacing: spacing,
                      children: episodes.map((episode) {
                        final current = episode.index == playback.episode.index;
                        return SizedBox(
                          width: itemWidth,
                          child: InkWell(
                            onTap: () => playback.switchEpisode(
                              episodes.indexOf(episode),
                            ),
                            child: Container(
                              height: 34,
                              alignment: Alignment.center,
                              decoration: BoxDecoration(
                                borderRadius: AtsumeRadii.sm,
                                color: current
                                    ? colors.ink
                                    : Colors.transparent,
                                border: Border.all(
                                  color: current ? colors.ink : colors.hairline,
                                ),
                              ),
                              child: Text(
                                episode.index.toString().padLeft(2, '0'),
                                style: textTheme.labelMedium?.copyWith(
                                  fontSize: 11.5,
                                  color: current
                                      ? colors.ground
                                      : episode.watched
                                      ? colors.muted
                                      : colors.ink,
                                ),
                              ),
                            ),
                          ),
                        );
                      }).toList(),
                    );
                  },
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}
