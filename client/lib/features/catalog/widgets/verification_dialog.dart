import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/work_detail_controller.dart';
import '../data/catalog_repository.dart';
import '../model/work_models.dart';

/// 人机验证弹窗：拉起本机可见浏览器，让用户完成滑块/点选，再回传结果。
///
/// 验证必须在真实浏览器窗口里完成：滑块轨迹、点选和 Turnstile 依赖真实渲染，
/// 截图回传或脚本模拟既不稳定，也容易被站点判成机器人。
class VerificationDialog extends StatefulWidget {
  const VerificationDialog({
    super.key,
    required this.controller,
    required this.source,
    required this.url,
    required this.sourceLabel,
  });

  final WorkDetailController controller;

  /// 脚本名，后端按它保存验证后的 Cookie。
  final String source;

  /// 需要验证的页面地址。
  final String url;

  /// 给用户看的来源名称。
  final String sourceLabel;

  @override
  State<VerificationDialog> createState() => _VerificationDialogState();
}

class _VerificationDialogState extends State<VerificationDialog> {
  CaptchaSession? _session;
  Timer? _pollTimer;
  bool _busy = true;
  bool _finished = false;
  String _message = '正在打开本机浏览器窗口…';
  String? _error;

  @override
  void initState() {
    super.initState();
    unawaited(_start());
  }

  Future<void> _start() async {
    setState(() {
      _busy = true;
      _error = null;
      _message = '正在打开本机浏览器窗口…';
    });
    try {
      final session = await widget.controller.startVerificationFor(
        source: widget.source,
        url: widget.url,
      );
      if (!mounted) {
        return;
      }
      setState(() {
        _session = session;
        _busy = false;
        _message = session.message.isEmpty
            ? '请在浏览器窗口里完成验证，然后点击“我已完成验证”。'
            : session.message;
      });
      _pollTimer?.cancel();
      _pollTimer = Timer.periodic(
        const Duration(seconds: 2),
        (_) => unawaited(_refreshStatus()),
      );
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _busy = false;
        _error = _messageOf(error);
        _message = '浏览器窗口没有打开。可以重试，或先取消。';
      });
    }
  }

  Future<void> _refreshStatus() async {
    final session = _session;
    if (session == null || _busy || _finished) {
      return;
    }
    try {
      final status = await widget.controller.verificationStatus(session.id);
      if (!mounted) {
        return;
      }
      if (status.isExpired) {
        _pollTimer?.cancel();
        setState(() {
          _session = null;
          _message = '浏览器窗口已关闭，请重新打开验证。';
        });
        return;
      }
      if (status.message.isNotEmpty) {
        setState(() => _message = status.message);
      }
    } catch (_) {
      // 状态轮询失败不打断用户：浏览器窗口可能仍在，下一次轮询会重试。
    }
  }

  Future<void> _complete() async {
    final session = _session;
    if (session == null || _busy) {
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final result = await widget.controller.completeVerification(session.id);
      if (!mounted) {
        return;
      }
      if (result.isVerified) {
        _finished = true;
        _pollTimer?.cancel();
        Navigator.of(context).pop(true);
        return;
      }
      setState(() {
        _busy = false;
        _message = result.message.isEmpty
            ? '还没有读取到验证后的 Cookie，请确认验证已通过后再试一次。'
            : result.message;
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _busy = false;
        _error = _messageOf(error);
      });
    }
  }

  Future<void> _cancel() async {
    final session = _session;
    _finished = true;
    _pollTimer?.cancel();
    if (session != null) {
      try {
        await widget.controller.cancelVerification(session.id);
      } catch (_) {
        // 关闭窗口失败不影响用户退出弹窗，后端会按超时自行清理。
      }
    }
    if (mounted) {
      Navigator.of(context).pop(false);
    }
  }

  @override
  void dispose() {
    _pollTimer?.cancel();
    final session = _session;
    if (!_finished && session != null) {
      unawaited(widget.controller.cancelVerification(session.id));
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final hasSession = _session != null;

    return PopScope(
      canPop: false,
      child: Dialog(
        backgroundColor: colors.panel,
        insetPadding: const EdgeInsets.all(24),
        shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
        child: SizedBox(
          width: 520,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Container(
                padding: const EdgeInsets.fromLTRB(24, 18, 24, 16),
                decoration: BoxDecoration(
                  border: Border(bottom: BorderSide(color: colors.hairline)),
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text('需要人机验证', style: textTheme.titleMedium),
                    const SizedBox(height: 4),
                    Text(
                      '「${widget.sourceLabel}」在读取播放地址前要求完成验证。',
                      style: textTheme.bodySmall,
                    ),
                  ],
                ),
              ),
              Padding(
                padding: const EdgeInsets.fromLTRB(24, 18, 24, 8),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(_message, style: textTheme.bodyMedium),
                    if (_error != null) ...<Widget>[
                      const SizedBox(height: 10),
                      Text(
                        _error!,
                        style: textTheme.bodySmall?.copyWith(
                          color: colors.danger,
                        ),
                      ),
                    ],
                    const SizedBox(height: 14),
                    Text(
                      '浏览器窗口由本机 Chrome 或 Edge 打开。完成滑块、点选或 Turnstile 后，'
                      '回到这里点击“我已完成验证”，验证结果会保存给这个来源。',
                      style: textTheme.bodySmall?.copyWith(color: colors.muted),
                    ),
                  ],
                ),
              ),
              Container(
                padding: const EdgeInsets.fromLTRB(24, 12, 24, 14),
                decoration: BoxDecoration(
                  border: Border(top: BorderSide(color: colors.hairline)),
                ),
                child: Row(
                  children: <Widget>[
                    if (!hasSession && !_busy)
                      TextButton(
                        onPressed: () => unawaited(_start()),
                        style: TextButton.styleFrom(
                          foregroundColor: colors.accent,
                          padding: const EdgeInsets.symmetric(
                            horizontal: 10,
                            vertical: 6,
                          ),
                          minimumSize: Size.zero,
                          tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                          textStyle: textTheme.bodySmall,
                        ),
                        child: const Text('重新打开'),
                      ),
                    const Spacer(),
                    TextButton(
                      onPressed: _busy ? null : () => unawaited(_cancel()),
                      style: TextButton.styleFrom(
                        foregroundColor: colors.ink,
                        padding: const EdgeInsets.symmetric(
                          horizontal: 12,
                          vertical: 6,
                        ),
                        minimumSize: Size.zero,
                        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                        textStyle: textTheme.bodySmall,
                      ),
                      child: const Text('取消'),
                    ),
                    const SizedBox(width: 6),
                    FilledButton(
                      onPressed: _busy || !hasSession
                          ? null
                          : () => unawaited(_complete()),
                      style: FilledButton.styleFrom(
                        backgroundColor: colors.accent,
                        foregroundColor: colors.onAccent,
                        shape: const RoundedRectangleBorder(
                          borderRadius: AtsumeRadii.md,
                        ),
                        padding: const EdgeInsets.symmetric(
                          horizontal: 14,
                          vertical: 10,
                        ),
                        minimumSize: Size.zero,
                        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                        textStyle: textTheme.bodySmall,
                      ),
                      child: const Text('我已完成验证'),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  String _messageOf(Object error) {
    if (error is CatalogException) {
      return error.message;
    }
    return '验证窗口启动失败：$error';
  }
}
