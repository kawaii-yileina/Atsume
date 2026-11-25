import 'package:material_ui/material_ui.dart';

import '../theater_style.dart';
import 'theater_controls.dart';

/// 剧场进度条：缓冲段 + 已播段 + 悬停/拖动圆点 + 时间预览气泡。
class TheaterSeekBar extends StatefulWidget {
  const TheaterSeekBar({
    super.key,
    required this.position,
    required this.duration,
    required this.buffer,
    required this.onSeek,
  });

  final Duration position;
  final Duration duration;
  final Duration buffer;
  final ValueChanged<Duration> onSeek;

  @override
  State<TheaterSeekBar> createState() => _TheaterSeekBarState();
}

class _TheaterSeekBarState extends State<TheaterSeekBar> {
  bool _hovering = false;
  double? _hoverRatio;
  double? _dragRatio;

  double _ratio(Duration value) {
    final total = widget.duration.inMilliseconds;
    if (total <= 0) {
      return 0;
    }
    return (value.inMilliseconds / total).clamp(0.0, 1.0);
  }

  void _seekTo(double dx, double width) {
    if (widget.duration <= Duration.zero || width <= 0) {
      return;
    }
    final ratio = (dx / width).clamp(0.0, 1.0);
    widget.onSeek(widget.duration * ratio);
  }

  @override
  Widget build(BuildContext context) {
    final played = _dragRatio ?? _ratio(widget.position);
    final buffered = _ratio(widget.buffer);
    final hover = _hoverRatio;

    return LayoutBuilder(
      builder: (context, constraints) {
        final width = constraints.maxWidth;
        return MouseRegion(
          cursor: SystemMouseCursors.click,
          onEnter: (_) => setState(() => _hovering = true),
          onExit: (_) => setState(() {
            _hovering = false;
            _hoverRatio = null;
          }),
          onHover: (event) {
            if (width <= 0) {
              return;
            }
            setState(() {
              _hoverRatio = (event.localPosition.dx / width).clamp(0.0, 1.0);
            });
          },
          child: GestureDetector(
            behavior: HitTestBehavior.opaque,
            onTapDown: (details) {
              setState(() {
                _hoverRatio = (details.localPosition.dx / width).clamp(
                  0.0,
                  1.0,
                );
              });
              _seekTo(details.localPosition.dx, width);
            },
            onHorizontalDragStart: (details) {
              setState(() {
                _dragRatio = (details.localPosition.dx / width).clamp(0.0, 1.0);
              });
            },
            onHorizontalDragUpdate: (details) {
              setState(() {
                _dragRatio = (details.localPosition.dx / width).clamp(0.0, 1.0);
                _hoverRatio = _dragRatio;
              });
            },
            onHorizontalDragEnd: (_) {
              final ratio = _dragRatio;
              setState(() => _dragRatio = null);
              if (ratio != null && widget.duration > Duration.zero) {
                widget.onSeek(widget.duration * ratio);
              }
            },
            onHorizontalDragCancel: () => setState(() => _dragRatio = null),
            child: SizedBox(
              height: 30,
              width: double.infinity,
              child: Stack(
                clipBehavior: Clip.none,
                alignment: Alignment.centerLeft,
                children: <Widget>[
                  // 悬停时轨道加粗，是 ArtPlayer 一类播放器的常见反馈。
                  AnimatedPositioned(
                    duration: const Duration(milliseconds: 120),
                    curve: Curves.easeOut,
                    left: 0,
                    right: 0,
                    top: _hovering || _dragRatio != null ? 12 : 13,
                    child: Container(
                      height: _hovering || _dragRatio != null ? 6 : 4,
                      decoration: BoxDecoration(
                        color: TheaterColors.line,
                        borderRadius: BorderRadius.circular(999),
                      ),
                    ),
                  ),
                  Positioned(
                    left: 0,
                    top: _hovering || _dragRatio != null ? 12 : 13,
                    child: Container(
                      height: _hovering || _dragRatio != null ? 6 : 4,
                      width: width * buffered,
                      decoration: BoxDecoration(
                        color: const Color(0x52EDEAE3),
                        borderRadius: BorderRadius.circular(999),
                      ),
                    ),
                  ),
                  Positioned(
                    left: 0,
                    top: _hovering || _dragRatio != null ? 12 : 13,
                    child: Container(
                      height: _hovering || _dragRatio != null ? 6 : 4,
                      width: width * played,
                      decoration: BoxDecoration(
                        color: TheaterColors.accent,
                        borderRadius: BorderRadius.circular(999),
                      ),
                    ),
                  ),
                  if (_hovering || _dragRatio != null)
                    Positioned(
                      left: width * played - 6,
                      top: 9,
                      child: Container(
                        width: 12,
                        height: 12,
                        decoration: const BoxDecoration(
                          color: TheaterColors.accent,
                          shape: BoxShape.circle,
                          boxShadow: <BoxShadow>[
                            BoxShadow(color: Color(0x66000000), blurRadius: 4),
                          ],
                        ),
                      ),
                    ),
                  if (hover != null && width >= 80)
                    Positioned(
                      left: (width * hover - 34).clamp(0.0, width - 68),
                      top: -22,
                      child: IgnorePointer(
                        child: Container(
                          width: 68,
                          padding: const EdgeInsets.symmetric(
                            horizontal: 8,
                            vertical: 5,
                          ),
                          alignment: Alignment.center,
                          decoration: BoxDecoration(
                            color: const Color(0xF0121519),
                            borderRadius: BorderRadius.circular(6),
                            border: Border.all(
                              color: _dragRatio != null
                                  ? TheaterColors.accent
                                  : const Color(0x26EDEAE3),
                            ),
                          ),
                          child: Text(
                            formatPlaybackTime(widget.duration * hover),
                            textAlign: TextAlign.center,
                            style: TheaterText.clock.copyWith(
                              fontSize: 11,
                              color: TheaterColors.ink,
                            ),
                          ),
                        ),
                      ),
                    ),
                ],
              ),
            ),
          ),
        );
      },
    );
  }
}
