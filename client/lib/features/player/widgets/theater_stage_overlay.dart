import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/playback_controller.dart';
import '../theater_style.dart';

/// 画面中央的状态层：加载转圈、加载失败重试、缓冲提示和暂停大按钮。
///
/// 底栏只在角落显示“缓冲中”时，黑屏根本看不出发生了什么；
/// 这里把状态放在画面中央，并给出等待时间和失败后的下一步操作。
class TheaterStageOverlay extends StatelessWidget {
  const TheaterStageOverlay({
    super.key,
    required this.playback,
    required this.onRetry,
    required this.onOpenEpisodes,
  });

  final PlaybackController playback;
  final VoidCallback onRetry;
  final VoidCallback onOpenEpisodes;

  @override
  Widget build(BuildContext context) {
    if (playback.loadFailed) {
      return Center(
        key: const Key('theater-load-error'),
        child: _LoadErrorCard(
          message: playback.error ?? '这个片源没有响应。',
          onRetry: onRetry,
          onOpenEpisodes: onOpenEpisodes,
        ),
      );
    }
    if (playback.loading) {
      return Center(
        key: const Key('theater-loading'),
        child: _LoadingIndicator(playback: playback),
      );
    }
    if (playback.buffering) {
      return const Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            SizedBox(
              width: 28,
              height: 28,
              child: CircularProgressIndicator(
                strokeWidth: 2.2,
                color: TheaterColors.accent,
                backgroundColor: TheaterColors.line,
              ),
            ),
            SizedBox(height: 10),
            Text('缓冲中', style: TheaterText.clock),
          ],
        ),
      );
    }
    if (!playback.playing) {
      return Center(child: _CenterPlayButton(onPressed: playback.playOrPause));
    }
    return const SizedBox.shrink();
  }
}

class _LoadingIndicator extends StatelessWidget {
  const _LoadingIndicator({required this.playback});

  final PlaybackController playback;

  @override
  Widget build(BuildContext context) {
    final seconds = playback.loadingElapsed.inSeconds;
    final source = playback.source;
    final parts = <String>['已等待 $seconds 秒'];
    final quality = source.quality.trim();
    if (quality.isNotEmpty && quality != '—') {
      parts.add(quality);
    }
    if (source.label.trim().isNotEmpty) {
      parts.add(source.label.trim());
    }
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: <Widget>[
        const SizedBox(
          width: 38,
          height: 38,
          child: CircularProgressIndicator(
            strokeWidth: 2.4,
            color: TheaterColors.accent,
            backgroundColor: TheaterColors.line,
          ),
        ),
        const SizedBox(height: 16),
        const Text(
          '正在加载视频',
          style: TextStyle(
            fontFamily: AtsumeFonts.body,
            fontFamilyFallback: AtsumeFonts.bodyFallback,
            fontSize: 13.5,
            color: TheaterColors.ink,
            shadows: <Shadow>[Shadow(color: Color(0xCC000000), blurRadius: 4)],
          ),
        ),
        const SizedBox(height: 6),
        Text(parts.join(' · '), style: TheaterText.clock),
        if (seconds >= 8) ...<Widget>[
          const SizedBox(height: 10),
          Text(
            '网络较慢，可以继续等待，或返回换一个片源。',
            style: TheaterText.clock.copyWith(
              fontSize: 10.5,
              color: TheaterColors.muted,
            ),
          ),
        ],
      ],
    );
  }
}

class _LoadErrorCard extends StatelessWidget {
  const _LoadErrorCard({
    required this.message,
    required this.onRetry,
    required this.onOpenEpisodes,
  });

  final String message;
  final VoidCallback onRetry;
  final VoidCallback onOpenEpisodes;

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: () {},
      child: Container(
        constraints: const BoxConstraints(maxWidth: 430),
        margin: const EdgeInsets.symmetric(horizontal: 24),
        padding: const EdgeInsets.fromLTRB(24, 22, 24, 18),
        decoration: BoxDecoration(
          color: const Color(0xF214171B),
          borderRadius: BorderRadius.circular(12),
          border: Border.all(color: const Color(0x26EDEAE3)),
          boxShadow: const <BoxShadow>[
            BoxShadow(
              color: Color(0x80000000),
              blurRadius: 30,
              offset: Offset(0, 12),
            ),
          ],
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            const Text(
              '视频没能加载出来',
              style: TextStyle(
                fontFamily: AtsumeFonts.body,
                fontFamilyFallback: AtsumeFonts.bodyFallback,
                fontSize: 15,
                height: 1.4,
                color: TheaterColors.ink,
              ),
            ),
            const SizedBox(height: 8),
            Text(
              message,
              style: TheaterText.control.copyWith(
                height: 1.55,
                color: TheaterColors.muted,
                shadows: const <Shadow>[],
              ),
            ),
            const SizedBox(height: 16),
            Row(
              mainAxisAlignment: MainAxisAlignment.end,
              children: <Widget>[
                _CardAction(
                  label: '换源 / 选集',
                  onPressed: onOpenEpisodes,
                  filled: false,
                ),
                const SizedBox(width: 8),
                _CardAction(label: '重试', onPressed: onRetry, filled: true),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class _CardAction extends StatelessWidget {
  const _CardAction({
    required this.label,
    required this.onPressed,
    required this.filled,
  });

  final String label;
  final VoidCallback onPressed;
  final bool filled;

  @override
  Widget build(BuildContext context) {
    return TextButton(
      onPressed: onPressed,
      style: TextButton.styleFrom(
        foregroundColor: filled ? TheaterColors.background : TheaterColors.ink,
        backgroundColor: filled ? TheaterColors.accent : Colors.transparent,
        overlayColor: filled
            ? const Color(0x33FFFFFF)
            : const Color(0x1FEDEAE3),
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
        minimumSize: Size.zero,
        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(8),
          side: filled
              ? BorderSide.none
              : const BorderSide(color: Color(0x33EDEAE3)),
        ),
        textStyle: TheaterText.control.copyWith(fontSize: 12.5),
      ),
      child: Text(label),
    );
  }
}

class _CenterPlayButton extends StatelessWidget {
  const _CenterPlayButton({required this.onPressed});

  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    return Tooltip(
      message: '播放',
      child: IconButton(
        key: const Key('theater-center-play'),
        onPressed: onPressed,
        icon: const Icon(
          Icons.play_arrow_rounded,
          size: 38,
          color: Colors.white,
        ),
        padding: EdgeInsets.zero,
        constraints: const BoxConstraints.tightFor(width: 76, height: 76),
        style: IconButton.styleFrom(
          backgroundColor: const Color(0xA6000000),
          side: const BorderSide(color: Color(0x33FFFFFF)),
          shape: const CircleBorder(),
        ),
      ),
    );
  }
}
