import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/playback_controller.dart';
import '../controller/player_danmaku_controller.dart';
import '../controller/theater_chrome_controller.dart';
import 'settings/theater_episodes_panel.dart';
import 'settings/theater_settings_panel.dart';

/// 右侧滑出面板：选集与播放设置。
///
/// 面板属于站点层，使用纸感浅色，不跟剧场深色控件混用。
class TheaterPanels extends StatefulWidget {
  const TheaterPanels({
    super.key,
    required this.playback,
    required this.danmaku,
    required this.chrome,
    required this.onOpenDanmakuSource,
  });

  final PlaybackController playback;
  final PlayerDanmakuController danmaku;
  final TheaterChromeController chrome;
  final VoidCallback onOpenDanmakuSource;

  @override
  State<TheaterPanels> createState() => _TheaterPanelsState();
}

class _TheaterPanelsState extends State<TheaterPanels> {
  // 关闭动画期间 chrome.panel 已经变成 null，保留最后一次内容，
  // 避免设置面板滑出时内容突然变成选集。
  TheaterPanel _lastPanel = TheaterPanel.episodes;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<NexusColors>()!;
    final chrome = widget.chrome;
    final playback = widget.playback;
    final open = chrome.panelOpen;
    if (chrome.panel != null) {
      _lastPanel = chrome.panel!;
    }

    return LayoutBuilder(
      builder: (context, constraints) {
        final width = math.min(400.0, constraints.maxWidth * 0.92);
        return Stack(
          children: <Widget>[
            if (open)
              Positioned.fill(
                child: GestureDetector(
                  behavior: HitTestBehavior.opaque,
                  onTap: chrome.closePanel,
                ),
              ),
            Align(
              alignment: Alignment.centerRight,
              child: IgnorePointer(
                ignoring: !open,
                child: AnimatedSlide(
                  duration: const Duration(milliseconds: 220),
                  curve: Curves.easeOutCubic,
                  offset: open ? Offset.zero : const Offset(1, 0),
                  child: SizedBox(
                    width: width,
                    height: constraints.maxHeight,
                    child: Material(
                      color: colors.panel,
                      borderRadius: NexusRadii.lg,
                      clipBehavior: Clip.antiAlias,
                      child: DecoratedBox(
                        decoration: BoxDecoration(
                          borderRadius: NexusRadii.lg,
                          border: Border(
                            left: BorderSide(color: colors.strong),
                          ),
                        ),
                        child: _lastPanel == TheaterPanel.settings
                            ? TheaterSettingsPanel(
                                playback: playback,
                                danmaku: widget.danmaku,
                                onOpenDanmakuSource: widget.onOpenDanmakuSource,
                                onClose: chrome.closePanel,
                              )
                            : TheaterEpisodesPanel(
                                playback: playback,
                                onClose: chrome.closePanel,
                              ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ],
        );
      },
    );
  }
}
