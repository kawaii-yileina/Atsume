import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../model/work_models.dart';

/// 搜索加载中的骨架行。
class CatalogSkeleton extends StatelessWidget {
  const CatalogSkeleton({super.key});

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;

    return Column(
      children: List<Widget>.generate(3, (index) {
        return Container(
          padding: const EdgeInsets.symmetric(vertical: 12),
          decoration: BoxDecoration(
            border: Border(bottom: BorderSide(color: colors.hairline)),
          ),
          child: Row(
            children: <Widget>[
              const SizedBox(width: 34),
              Container(
                width: 64,
                height: 90,
                decoration: BoxDecoration(
                  color: colors.panel,
                  borderRadius: AtsumeRadii.md,
                ),
              ),
              const SizedBox(width: 18),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Container(
                      height: 12,
                      width: index == 0 ? 240 : 180,
                      decoration: BoxDecoration(
                        color: colors.panel,
                        borderRadius: AtsumeRadii.sm,
                      ),
                    ),
                    const SizedBox(height: 9),
                    Container(
                      height: 9,
                      width: 130,
                      decoration: BoxDecoration(
                        color: colors.panel,
                        borderRadius: AtsumeRadii.sm,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        );
      }),
    );
  }
}

/// 空闲状态：说明能搜什么，并展示后端返回的热门词。
class CatalogIdleState extends StatelessWidget {
  const CatalogIdleState({
    super.key,
    required this.hotKeywords,
    required this.onSearch,
  });

  final List<String> hotKeywords;
  final ValueChanged<String> onSearch;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Padding(
      padding: const EdgeInsets.only(top: 24),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text('输入关键词开始检索', style: textTheme.headlineSmall),
          const SizedBox(height: 8),
          Text(
            '搜索会同时查询本地已启用的来源。结果只展示作品基础信息，点整行进入详情，再选择播放源。',
            style: textTheme.bodySmall,
          ),
          if (hotKeywords.isNotEmpty) ...<Widget>[
            const SizedBox(height: 34),
            Text('热门', style: textTheme.labelSmall),
            const SizedBox(height: 12),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: <Widget>[
                for (final keyword in hotKeywords)
                  InkWell(
                    onTap: () => onSearch(keyword),
                    child: Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 14,
                        vertical: 8,
                      ),
                      decoration: BoxDecoration(
                        border: Border.all(color: colors.hairline),
                        borderRadius: AtsumeRadii.md,
                      ),
                      child: Text(keyword, style: textTheme.bodyMedium),
                    ),
                  ),
              ],
            ),
          ],
          const SizedBox(height: 34),
          Text(
            '搜索会同时查询本地已启用的来源；左侧可切换番剧和影视。',
            style: textTheme.bodySmall?.copyWith(color: colors.muted),
          ),
        ],
      ),
    );
  }
}

/// 统一的结果状态：空结果、失败、没有来源。
class CatalogMessageState extends StatelessWidget {
  const CatalogMessageState({
    super.key,
    required this.title,
    required this.message,
    this.actions = const <Widget>[],
  });

  final String title;
  final String message;
  final List<Widget> actions;

  @override
  Widget build(BuildContext context) {
    final textTheme = Theme.of(context).textTheme;

    return Padding(
      padding: const EdgeInsets.only(top: 26),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(title, style: textTheme.titleMedium?.copyWith(fontSize: 15)),
          const SizedBox(height: 8),
          Text(message, style: textTheme.bodySmall),
          if (actions.isNotEmpty) ...<Widget>[
            const SizedBox(height: 16),
            Wrap(spacing: 8, runSpacing: 8, children: actions),
          ],
        ],
      ),
    );
  }
}

/// 来源失败提示：告诉用户结果可能不完整，并给出失败来源和原因。
///
/// 只负责展示，不在这里判断哪些来源应该提示；过滤规则放在 controller，
/// 避免页面和搜索状态各维护一套判断。
class CatalogSourceWarning extends StatelessWidget {
  const CatalogSourceWarning({super.key, required this.sources, this.onRetry});

  final List<SearchSourceHealth> sources;
  final VoidCallback? onRetry;

  @override
  Widget build(BuildContext context) {
    if (sources.isEmpty) {
      return const SizedBox.shrink();
    }
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final visible = sources.take(3).toList(growable: false);
    final hiddenCount = sources.length - visible.length;

    return Container(
      width: double.infinity,
      padding: const EdgeInsets.fromLTRB(14, 12, 14, 12),
      decoration: BoxDecoration(
        color: colors.accent.withValues(alpha: 0.06),
        border: Border.all(color: colors.accent.withValues(alpha: 0.28)),
        borderRadius: AtsumeRadii.md,
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Padding(
            padding: const EdgeInsets.only(top: 1),
            child: Icon(Icons.error_outline, size: 17, color: colors.accent),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  '部分来源最近请求失败',
                  style: textTheme.bodySmall?.copyWith(
                    fontSize: 12.5,
                    color: colors.ink,
                  ),
                ),
                const SizedBox(height: 5),
                Text(
                  '下面这些来源没有正常返回结果，当前结果可能不完整。',
                  style: textTheme.bodySmall?.copyWith(
                    fontSize: 11.5,
                    color: colors.muted,
                  ),
                ),
                const SizedBox(height: 7),
                for (final source in visible)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 3),
                    child: Text(
                      '${source.displayName} · ${source.reasonText}',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.labelSmall?.copyWith(
                        fontSize: 10.5,
                        color: colors.muted,
                      ),
                    ),
                  ),
                if (hiddenCount > 0)
                  Text(
                    '另有 $hiddenCount 个来源也失败了',
                    style: textTheme.labelSmall?.copyWith(
                      fontSize: 10.5,
                      color: colors.muted,
                    ),
                  ),
              ],
            ),
          ),
          if (onRetry != null) ...<Widget>[
            const SizedBox(width: 10),
            TextButton(
              onPressed: onRetry,
              style: TextButton.styleFrom(
                foregroundColor: colors.accent,
                minimumSize: Size.zero,
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                padding: const EdgeInsets.symmetric(horizontal: 6),
              ),
              child: const Text('重试', style: TextStyle(fontSize: 12)),
            ),
          ],
        ],
      ),
    );
  }
}

/// 与站点其他按钮一致的描边操作。
class CatalogAction extends StatelessWidget {
  const CatalogAction({
    super.key,
    required this.label,
    required this.onPressed,
    this.primary = false,
  });

  final String label;
  final VoidCallback? onPressed;
  final bool primary;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return OutlinedButton(
      onPressed: onPressed,
      style: OutlinedButton.styleFrom(
        foregroundColor: primary ? colors.onAccent : colors.ink,
        backgroundColor: primary ? colors.accent : Colors.transparent,
        side: BorderSide(color: primary ? colors.accent : colors.hairline),
        shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 11),
        minimumSize: Size.zero,
        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
        textStyle: textTheme.bodySmall,
      ),
      child: Text(label),
    );
  }
}
