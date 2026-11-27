import 'dart:ui' as ui;

import 'package:material_ui/material_ui.dart';

import '../../../../core/image/atsume_image.dart';
import '../../../../design/tokens.dart';
import '../../../favorites/widgets/favorite_menu_button.dart';
import '../../model/work_models.dart';
import 'work_detail_score.dart';

/// 首屏：封面、标题、评分与评分分布。
class WorkDetailHero extends StatelessWidget {
  const WorkDetailHero({
    super.key,
    required this.detail,
    required this.item,
    required this.imageProxyUrl,
  });

  final WorkDetail detail;
  final WorkItem item;
  final String Function(String) imageProxyUrl;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final summary = detail.summary;
    final meta = detail.animeMeta;

    final cover = meta?.coverUrl.isNotEmpty == true
        ? meta!.coverUrl
        : (summary.coverUrl.isNotEmpty ? summary.coverUrl : item.coverUrl);
    // 收藏存原始封面地址，展示走本地图片代理，避免动态端口被写进收藏记录。
    final displayCover = imageProxyUrl(cover);

    final year =
        summary.year ??
        (meta?.airDate.isNotEmpty == true && meta!.airDate.length >= 4
            ? int.tryParse(meta.airDate.substring(0, 4))
            : null);
    final units = summary.totalUnits ?? meta?.totalEpisodes;
    final unitSuffix = switch (summary.type) {
      WorkType.novel => '章',
      WorkType.comic => '话',
      _ => '集',
    };
    final metaParts = <String>[
      summary.type.label,
      if (year != null) '$year',
      if (summary.region.isNotEmpty) summary.region,
      if (summary.statusText.isNotEmpty) summary.statusText,
      if (units != null && units > 0) '$units $unitSuffix',
    ];

    final title = summary.title.isNotEmpty ? summary.title : item.title;
    final original = summary.originalTitle.isNotEmpty
        ? summary.originalTitle
        : (meta != null && meta.name.isNotEmpty
              ? meta.name
              : item.originalTitle);
    // 与后端 FavoriteKeyUtils 对齐：优先来源页地址，没有再退回详情地址。
    final favoriteKey = summary.sourceUrl.isNotEmpty
        ? summary.sourceUrl
        : (summary.detailUrl.isNotEmpty ? summary.detailUrl : item.detailUrl);

    final favorite = favoriteKey.isEmpty
        ? null
        : FavoriteMenuButton(
            contentType: summary.type.value,
            contentKey: favoriteKey,
            source: summary.sourceName.isNotEmpty
                ? summary.sourceName
                : item.sourceName,
            title: title,
            coverUrl: cover,
            detailUrl: favoriteKey,
            tags: meta?.tags ?? const <String>[],
          );

    return LayoutBuilder(
      builder: (context, constraints) {
        final wide = constraints.maxWidth >= 900;
        final posterWidth = wide ? 220.0 : 176.0;
        final posterHeight = posterWidth * 310 / 220;

        final posterBlock = SizedBox(
          width: posterWidth + 28,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              WorkDetailPosterWithAura(
                url: displayCover,
                label: summary.type.label,
                width: posterWidth,
                height: posterHeight,
              ),
              if (favorite != null) ...<Widget>[
                const SizedBox(height: 14),
                Align(alignment: Alignment.centerLeft, child: favorite),
              ],
            ],
          ),
        );

        final infoBlock = Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Text(
              title.isEmpty ? '未命名作品' : title,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: textTheme.displaySmall?.copyWith(fontSize: wide ? 27 : 23),
            ),
            if (original.isNotEmpty && original != title) ...<Widget>[
              const SizedBox(height: 6),
              Text(
                original,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: textTheme.bodyMedium?.copyWith(
                  fontSize: 13,
                  color: colors.muted,
                ),
              ),
            ],
            if (metaParts.isNotEmpty) ...<Widget>[
              const SizedBox(height: 14),
              Wrap(
                spacing: 12,
                runSpacing: 6,
                children: <Widget>[
                  for (final part in metaParts)
                    Text(
                      part,
                      style: textTheme.labelMedium?.copyWith(
                        fontSize: 11.5,
                        color: colors.muted,
                      ),
                    ),
                ],
              ),
            ],
            const SizedBox(height: 20),
            if (meta != null)
              WorkDetailScoreBlock(meta: meta)
            else
              Text(
                '未匹配到 Bangumi 条目，评分、吐槽和角色暂时不可用。',
                style: textTheme.bodySmall?.copyWith(fontSize: 12.5),
              ),
          ],
        );

        final chart = meta == null
            ? null
            : WorkDetailRatingChart(counts: meta.ratingCounts);

        if (!wide) {
          return Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  posterBlock,
                  const SizedBox(width: 22),
                  Expanded(child: infoBlock),
                ],
              ),
              if (chart != null) ...<Widget>[
                const SizedBox(height: 26),
                ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 430),
                  child: chart,
                ),
              ],
            ],
          );
        }

        return Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            posterBlock,
            const SizedBox(width: 34),
            Expanded(child: infoBlock),
            if (chart != null) ...<Widget>[
              const SizedBox(width: 32),
              SizedBox(width: 356, child: chart),
            ],
          ],
        );
      },
    );
  }
}

/// 封面后面垫一层同图模糊色带，让首屏有颜色但不抢文字。
class WorkDetailPosterWithAura extends StatelessWidget {
  const WorkDetailPosterWithAura({
    super.key,
    required this.url,
    required this.label,
    required this.width,
    required this.height,
  });

  final String url;
  final String label;
  final double width;
  final double height;

  @override
  Widget build(BuildContext context) {
    final auraWidth = width + 28;
    final auraHeight = height + 28;

    return SizedBox(
      width: auraWidth,
      height: auraHeight,
      child: Stack(
        alignment: Alignment.center,
        children: <Widget>[
          if (url.isNotEmpty)
            Positioned.fill(
              child: ClipRRect(
                borderRadius: AtsumeRadii.xl,
                child: ImageFiltered(
                  imageFilter: ui.ImageFilter.blur(sigmaX: 26, sigmaY: 26),
                  child: Opacity(
                    opacity: 0.22,
                    child: AtsumeImage(
                      url,
                      errorWidget: const SizedBox.shrink(),
                    ),
                  ),
                ),
              ),
            ),
          WorkDetailPoster(
            url: url,
            label: label,
            width: width,
            height: height,
          ),
        ],
      ),
    );
  }
}

class WorkDetailPoster extends StatelessWidget {
  const WorkDetailPoster({
    super.key,
    required this.url,
    required this.label,
    required this.width,
    required this.height,
  });

  final String url;
  final String label;
  final double width;
  final double height;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    final fallback = Container(
      color: colors.panel,
      alignment: Alignment.center,
      child: Text(label, style: textTheme.labelSmall),
    );

    return Container(
      width: width,
      height: height,
      decoration: BoxDecoration(
        borderRadius: AtsumeRadii.lg,
        border: Border.all(color: colors.hairline),
      ),
      clipBehavior: Clip.antiAlias,
      child: url.isEmpty
          ? fallback
          : AtsumeImage(url, placeholder: fallback, errorWidget: fallback),
    );
  }
}
