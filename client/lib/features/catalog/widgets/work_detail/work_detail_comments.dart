import 'dart:ui' as ui;

import 'package:material_ui/material_ui.dart';

import '../../../../core/image/atsume_image.dart';
import '../../../../design/tokens.dart';
import '../../model/work_models.dart';
import 'work_detail_formatters.dart';
import 'work_detail_text.dart';

class WorkDetailCommentRow extends StatelessWidget {
  const WorkDetailCommentRow({
    super.key,
    required this.comment,
    required this.imageProxyUrl,
  });

  final AnimeComment comment;
  final String Function(String) imageProxyUrl;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final name = comment.userName.isEmpty ? '匿名用户' : comment.userName;
    final date = formatCommentDate(comment.updatedAt);

    return Container(
      padding: const EdgeInsets.symmetric(vertical: 18),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: colors.hairline)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          WorkDetailCommentAvatar(
            url: imageProxyUrl(comment.avatarUrl),
            name: name,
          ),
          const SizedBox(width: 14),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  name,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: textTheme.labelMedium?.copyWith(
                    fontSize: 12.5,
                    color: colors.ink,
                  ),
                ),
                if (date.isNotEmpty) ...<Widget>[
                  const SizedBox(height: 4),
                  Text(
                    date,
                    style: textTheme.labelSmall?.copyWith(
                      fontSize: 10.5,
                      color: colors.muted,
                    ),
                  ),
                ],
                const SizedBox(height: 8),
                WorkDetailExpandableText(
                  text: comment.content,
                  style: textTheme.bodySmall?.copyWith(
                    fontSize: 13,
                    height: 1.65,
                    color: colors.ink,
                  ),
                  maxLines: 6,
                ),
              ],
            ),
          ),
          // 评分固定靠右，和日期不在同一行，长昵称或没有日期都不会把日期挤歪。
          if (comment.rate > 0) ...<Widget>[
            const SizedBox(width: 16),
            WorkDetailCommentScore(rate: comment.rate),
          ],
        ],
      ),
    );
  }
}

/// 吐槽右侧的大号评分。
class WorkDetailCommentScore extends StatelessWidget {
  const WorkDetailCommentScore({super.key, required this.rate});

  final int rate;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;

    return Semantics(
      label: '评分 $rate 分',
      child: ExcludeSemantics(
        child: Text.rich(
          TextSpan(
            children: <InlineSpan>[
              TextSpan(
                text: '$rate',
                style: TextStyle(
                  fontSize: 24,
                  height: 1,
                  fontWeight: FontWeight.w600,
                  color: colors.accent,
                  fontFeatures: const <ui.FontFeature>[
                    ui.FontFeature.tabularFigures(),
                  ],
                ),
              ),
              TextSpan(
                text: ' 分',
                style: TextStyle(fontSize: 11, color: colors.muted),
              ),
            ],
          ),
          textAlign: TextAlign.right,
        ),
      ),
    );
  }
}

class WorkDetailCommentAvatar extends StatelessWidget {
  const WorkDetailCommentAvatar({
    super.key,
    required this.url,
    required this.name,
  });

  final String url;
  final String name;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final fallback = Container(
      color: colors.panel,
      alignment: Alignment.center,
      child: Text(
        name.characters.isEmpty ? '?' : name.characters.first,
        style: textTheme.labelSmall,
      ),
    );

    return ClipOval(
      child: SizedBox(
        width: 38,
        height: 38,
        child: url.isEmpty
            ? fallback
            : AtsumeImage(url, placeholder: fallback, errorWidget: fallback),
      ),
    );
  }
}

class WorkDetailCommentFooter extends StatelessWidget {
  const WorkDetailCommentFooter({
    super.key,
    required this.loading,
    required this.error,
    required this.hasMore,
    required this.onRetry,
  });

  final bool loading;
  final String? error;
  final bool hasMore;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    if (loading) {
      return Padding(
        padding: const EdgeInsets.symmetric(vertical: 18),
        child: Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: <Widget>[
            const SizedBox(
              width: 14,
              height: 14,
              child: CircularProgressIndicator(strokeWidth: 1.8),
            ),
            const SizedBox(width: 10),
            Text(
              '正在加载更多吐槽…',
              style: textTheme.bodySmall?.copyWith(
                fontSize: 12,
                color: colors.muted,
              ),
            ),
          ],
        ),
      );
    }
    if (error != null) {
      return Padding(
        padding: const EdgeInsets.symmetric(vertical: 12),
        child: Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: <Widget>[
            Flexible(
              child: Text(
                error!,
                style: textTheme.bodySmall?.copyWith(
                  fontSize: 12,
                  color: colors.danger,
                ),
              ),
            ),
            const SizedBox(width: 8),
            TextButton(onPressed: onRetry, child: const Text('重试')),
          ],
        ),
      );
    }
    if (!hasMore) {
      return Padding(
        padding: const EdgeInsets.symmetric(vertical: 20),
        child: Text(
          '已经看到全部吐槽了',
          textAlign: TextAlign.center,
          style: textTheme.bodySmall?.copyWith(
            fontSize: 12,
            color: colors.muted,
          ),
        ),
      );
    }
    return const SizedBox(height: 12);
  }
}
