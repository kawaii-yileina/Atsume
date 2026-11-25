import 'package:material_ui/material_ui.dart';

import '../controller/playback_controller.dart';
import '../theater_style.dart';
import 'theater_controls.dart';

/// 剧场顶栏：返回、剧名、当前集、弹幕与设置。
class TheaterTopBar extends StatelessWidget {
  const TheaterTopBar({
    super.key,
    required this.playback,
    required this.onBack,
  });

  final PlaybackController playback;
  final VoidCallback onBack;

  @override
  Widget build(BuildContext context) {
    final session = playback.session;
    final episode = playback.episode;

    return Container(
      padding: const EdgeInsets.fromLTRB(12, 10, 16, 46),
      decoration: const BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: <Color>[Color(0xF208090B), Color(0x0008090B)],
          stops: <double>[0, 1],
        ),
      ),
      child: Row(
        children: <Widget>[
          TheaterIconAction(
            icon: Icons.arrow_back,
            tooltip: '返回',
            onPressed: onBack,
          ),
          const SizedBox(width: 8),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                Text(
                  session.seriesTitle,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TheaterText.series,
                ),
                const SizedBox(height: 2),
                Text(
                  '${episode.label}${episode.title.isEmpty ? '' : ' · ${episode.title}'}',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TheaterText.episode,
                ),
              ],
            ),
          ),
          const SizedBox(width: 12),
        ],
      ),
    );
  }
}
