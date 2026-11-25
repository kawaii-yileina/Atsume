import 'package:canvas_danmaku/canvas_danmaku.dart';
import 'package:material_ui/material_ui.dart';

import '../controller/playback_controller.dart';
import '../controller/player_danmaku_controller.dart';
import '../model/danmaku_models.dart';

/// 视频画面上的弹幕层。
///
/// 数据按秒切分后由这里在播放位置推进时投递，拖动进度条会清屏并重新定位；
/// 弹幕本身只负责绘制，不参与播放控制。
class DanmakuLayer extends StatefulWidget {
  const DanmakuLayer({
    super.key,
    required this.playback,
    required this.danmaku,
  });

  final PlaybackController playback;
  final PlayerDanmakuController danmaku;

  @override
  State<DanmakuLayer> createState() => _DanmakuLayerState();
}

class _DanmakuLayerState extends State<DanmakuLayer> {
  DanmakuController<void>? _canvas;
  List<DanmakuComment> _comments = const <DanmakuComment>[];
  int _cursor = 0;
  Duration _lastPosition = Duration.zero;
  bool _paused = false;

  @override
  void initState() {
    super.initState();
    widget.playback.addListener(_onPlaybackChanged);
    widget.danmaku.addListener(_onDanmakuChanged);
  }

  @override
  void dispose() {
    widget.playback.removeListener(_onPlaybackChanged);
    widget.danmaku.removeListener(_onDanmakuChanged);
    super.dispose();
  }

  void _onCanvasCreated(DanmakuController<void> controller) {
    _canvas = controller;
    _applyOption();
    _resetSchedule();
  }

  void _onDanmakuChanged() {
    final comments = widget.danmaku.comments;
    if (!identical(comments, _comments)) {
      _comments = comments;
      _resetSchedule();
    }
    _applyOption();
    _syncPlayback();
  }

  void _onPlaybackChanged() {
    _syncPlayback();
  }

  void _applyOption() {
    final controller = _canvas;
    if (controller == null) {
      return;
    }
    final danmaku = widget.danmaku;
    controller.updateOption(
      controller.option.copyWith(
        fontSize: danmaku.fontSize,
        opacity: danmaku.opacity,
        duration: danmaku.durationSeconds,
        area: danmaku.displayArea,
        hideTop: danmaku.hideTop,
        hideBottom: danmaku.hideBottom,
        hideScroll: danmaku.hideScroll,
        strokeWidth: 1.6,
        safeArea: true,
      ),
    );
  }

  void _resetSchedule() {
    final controller = _canvas;
    if (controller == null) {
      return;
    }
    controller.clear();
    final position = widget.playback.position;
    _lastPosition = position;
    final offset = widget.danmaku.timeOffsetSeconds;
    final target = position.inMilliseconds / 1000.0 - offset;
    _cursor = _lowerBound(target - 0.25);
  }

  int _lowerBound(double seconds) {
    var low = 0;
    var high = _comments.length;
    while (low < high) {
      final middle = (low + high) >> 1;
      if (_comments[middle].time < seconds) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low;
  }

  void _syncPlayback() {
    final controller = _canvas;
    if (controller == null) {
      return;
    }
    final danmaku = widget.danmaku;
    if (!danmaku.enabled || _comments.isEmpty) {
      if (!_paused) {
        controller.pause();
        _paused = true;
      }
      return;
    }
    if (!widget.playback.playing) {
      if (!_paused) {
        controller.pause();
        _paused = true;
      }
      _lastPosition = widget.playback.position;
      return;
    }
    if (_paused) {
      controller.resume();
      _paused = false;
    }

    final position = widget.playback.position;
    final current = position.inMilliseconds / 1000.0;
    final previous = _lastPosition.inMilliseconds / 1000.0;
    final offset = danmaku.timeOffsetSeconds;

    // 向后拖动或跳转太远时清屏，从新位置重新找弹幕，避免把整段一次性喷出来。
    if (current + 0.2 < previous || current - previous > 3) {
      controller.clear();
      _cursor = _lowerBound(current - offset - 0.2);
    }

    final target = current - offset;
    while (_cursor < _comments.length &&
        _comments[_cursor].time <= target + 0.05) {
      final comment = _comments[_cursor++];
      if (comment.time >= target - 0.4) {
        controller.addDanmaku(_toContent(comment));
      }
    }
    _lastPosition = position;
  }

  DanmakuContentItem<void> _toContent(DanmakuComment comment) {
    final type = switch (comment.mode) {
      4 => DanmakuItemType.bottom,
      5 => DanmakuItemType.top,
      _ => DanmakuItemType.scroll,
    };
    final rgb = comment.color & 0xFFFFFF;
    final colorValue = rgb == 0 ? 0xFFFFFF : rgb;
    return DanmakuContentItem<void>(
      comment.content,
      color: Color(0xFF000000 | colorValue),
      type: type,
    );
  }

  @override
  Widget build(BuildContext context) {
    return IgnorePointer(
      child: Offstage(
        offstage: !widget.danmaku.enabled,
        child: DanmakuScreen<void>(
          createdController: _onCanvasCreated,
          option: DanmakuOption(
            fontSize: widget.danmaku.fontSize,
            opacity: widget.danmaku.opacity,
            duration: widget.danmaku.durationSeconds,
            area: widget.danmaku.displayArea,
            hideTop: widget.danmaku.hideTop,
            hideBottom: widget.danmaku.hideBottom,
            hideScroll: widget.danmaku.hideScroll,
            strokeWidth: 1.6,
            safeArea: true,
          ),
        ),
      ),
    );
  }
}
