import 'package:material_ui/material_ui.dart';

import '../../../core/image/atsume_image.dart';
import '../../../design/tokens.dart';
import '../controller/player_danmaku_controller.dart';
import '../model/danmaku_models.dart';

/// 弹幕源选择弹窗：搜索番剧 → 选分集，也可直接填 B 站 ss 号。
///
/// 做成站点纸感弹窗，不跟剧场深色控件混用；没有搜索结果时给明确原因。
class DanmakuSourceDialog extends StatefulWidget {
  const DanmakuSourceDialog({
    super.key,
    required this.controller,
    required this.initialKeyword,
  });

  final PlayerDanmakuController controller;
  final String initialKeyword;

  @override
  State<DanmakuSourceDialog> createState() => _DanmakuSourceDialogState();
}

class _DanmakuSourceDialogState extends State<DanmakuSourceDialog> {
  late final TextEditingController _keywordController = TextEditingController(
    text: widget.initialKeyword,
  );
  final TextEditingController _directController = TextEditingController();

  late String _sourceId = widget.controller.sourceId;
  List<DanmakuAnime> _results = const <DanmakuAnime>[];
  List<DanmakuEpisode> _episodes = const <DanmakuEpisode>[];
  DanmakuAnime? _selectedAnime;
  String? _error;
  bool _loading = false;
  bool _searching = false;

  @override
  void dispose() {
    _keywordController.dispose();
    _directController.dispose();
    super.dispose();
  }

  Future<void> _search() async {
    final keyword = _keywordController.text.trim();
    if (keyword.isEmpty) {
      setState(() => _error = '先输入番剧名称');
      return;
    }
    setState(() {
      _searching = true;
      _error = null;
      _results = const <DanmakuAnime>[];
      _episodes = const <DanmakuEpisode>[];
      _selectedAnime = null;
    });
    try {
      final results = await widget.controller.search(
        sourceId: _sourceId,
        keyword: keyword,
      );
      if (!mounted) {
        return;
      }
      setState(() {
        _results = results;
        _searching = false;
        if (results.isEmpty) {
          _error = _sourceId == 'bilibili'
              ? '没有找到对应的 B 站番剧，可以直接填 ss 号再试。'
              : '没有找到番剧';
        }
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _searching = false;
        _error = '搜索失败：$error';
      });
    }
  }

  Future<void> _chooseAnime(DanmakuAnime anime) async {
    setState(() {
      _loading = true;
      _error = null;
      _selectedAnime = anime;
      _episodes = const <DanmakuEpisode>[];
    });
    try {
      final episodes = await widget.controller.loadEpisodes(
        sourceId: anime.source,
        animeId: anime.id,
      );
      if (!mounted) {
        return;
      }
      setState(() {
        _loading = false;
        _episodes = episodes;
        if (episodes.isEmpty) {
          _error = '这个番剧没有可用的分集';
        }
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _loading = false;
        _error = '分集加载失败：$error';
      });
    }
  }

  Future<void> _openDirect() async {
    final raw = _directController.text.trim();
    if (raw.isEmpty) {
      setState(() => _error = '填入 B 站番剧链接或 ss 号');
      return;
    }
    final anime = DanmakuAnime(
      source: 'bilibili',
      id: raw,
      title: 'B 站番剧',
      subtitle: raw,
      coverUrl: '',
      year: '',
      episodeCount: 0,
    );
    await _chooseAnime(anime);
  }

  Future<void> _apply(DanmakuEpisode episode) async {
    final anime = _selectedAnime;
    if (anime == null) {
      return;
    }
    final index = _episodes.indexWhere((item) => item.id == episode.id);
    if (index < 0) {
      return;
    }
    setState(() => _loading = true);
    try {
      await widget.controller.applySelection(
        sourceId: _sourceId,
        anime: anime,
        episodes: _episodes,
        episodeIndex: index,
      );
      if (mounted) {
        Navigator.of(context).pop();
      }
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _loading = false;
        _error = '切换弹幕源失败：$error';
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return Dialog(
      backgroundColor: Colors.transparent,
      insetPadding: const EdgeInsets.symmetric(horizontal: 24, vertical: 32),
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 620, maxHeight: 680),
        child: Material(
          color: colors.panel,
          borderRadius: AtsumeRadii.lg,
          clipBehavior: Clip.antiAlias,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              Padding(
                padding: const EdgeInsets.fromLTRB(24, 18, 12, 14),
                child: Row(
                  children: <Widget>[
                    Text('选择弹幕源', style: textTheme.titleMedium),
                    const Spacer(),
                    IconButton(
                      onPressed: () => Navigator.of(context).pop(),
                      tooltip: '关闭',
                      icon: Icon(Icons.close, size: 18, color: colors.muted),
                      constraints: const BoxConstraints.tightFor(
                        width: 32,
                        height: 32,
                      ),
                    ),
                  ],
                ),
              ),
              Divider(height: 1, color: colors.hairline),
              Expanded(
                child: SingleChildScrollView(
                  padding: const EdgeInsets.fromLTRB(24, 18, 24, 24),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      _buildSources(colors, textTheme),
                      const SizedBox(height: 18),
                      Row(
                        children: <Widget>[
                          Expanded(
                            child: TextField(
                              controller: _keywordController,
                              textInputAction: TextInputAction.search,
                              onSubmitted: (_) => _search(),
                              decoration: const InputDecoration(
                                hintText: '番剧名称',
                                isDense: true,
                              ),
                            ),
                          ),
                          const SizedBox(width: 10),
                          FilledButton(
                            onPressed: _searching ? null : _search,
                            child: Text(_searching ? '搜索中…' : '搜索'),
                          ),
                        ],
                      ),
                      if (_sourceId == 'bilibili') ...<Widget>[
                        const SizedBox(height: 10),
                        Row(
                          children: <Widget>[
                            Expanded(
                              child: TextField(
                                controller: _directController,
                                onSubmitted: (_) => _openDirect(),
                                decoration: const InputDecoration(
                                  hintText: '或填 B 站番剧链接 / ss 号',
                                  isDense: true,
                                ),
                              ),
                            ),
                            const SizedBox(width: 10),
                            OutlinedButton(
                              onPressed: _openDirect,
                              child: const Text('读取'),
                            ),
                          ],
                        ),
                      ],
                      if (_error != null) ...<Widget>[
                        const SizedBox(height: 12),
                        Text(
                          _error!,
                          style: textTheme.bodySmall?.copyWith(
                            color: colors.danger,
                          ),
                        ),
                      ],
                      if (_loading) ...<Widget>[
                        const SizedBox(height: 20),
                        Row(
                          mainAxisSize: MainAxisSize.min,
                          children: <Widget>[
                            SizedBox(
                              width: 18,
                              height: 18,
                              child: CircularProgressIndicator(
                                strokeWidth: 2,
                                color: colors.accent,
                              ),
                            ),
                            const SizedBox(width: 10),
                            Text('正在读取分集…', style: textTheme.bodySmall),
                          ],
                        ),
                      ],
                      if (_episodes.isNotEmpty) ...<Widget>[
                        const SizedBox(height: 22),
                        Text('选择分集', style: textTheme.labelSmall),
                        const SizedBox(height: 10),
                        _buildEpisodes(colors, textTheme),
                      ] else if (_results.isNotEmpty) ...<Widget>[
                        const SizedBox(height: 22),
                        Text('匹配到的番剧', style: textTheme.labelSmall),
                        const SizedBox(height: 6),
                        for (final anime in _results)
                          _AnimeRow(
                            anime: anime,
                            selected: anime.id == _selectedAnime?.id,
                            onTap: () => _chooseAnime(anime),
                          ),
                      ],
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildSources(AtsumeColors colors, TextTheme textTheme) {
    return Wrap(
      spacing: 8,
      runSpacing: 8,
      children: <Widget>[
        for (final source in widget.controller.sources)
          Tooltip(
            message: source.enabled
                ? source.name
                : (source.message.isEmpty ? '不可用' : source.message),
            child: ChoiceChip(
              label: Text(source.name),
              selected: source.id == _sourceId,
              onSelected: source.enabled
                  ? (_) => setState(() {
                      _sourceId = source.id;
                      _results = const <DanmakuAnime>[];
                      _episodes = const <DanmakuEpisode>[];
                      _selectedAnime = null;
                      _error = null;
                    })
                  : null,
            ),
          ),
      ],
    );
  }

  Widget _buildEpisodes(AtsumeColors colors, TextTheme textTheme) {
    return LayoutBuilder(
      builder: (context, constraints) {
        const spacing = 8.0;
        const columns = 4;
        final width =
            (constraints.maxWidth - spacing * (columns - 1)) / columns;
        return Wrap(
          spacing: spacing,
          runSpacing: spacing,
          children: <Widget>[
            for (final episode in _episodes)
              SizedBox(
                width: width,
                child: InkWell(
                  onTap: () => _apply(episode),
                  borderRadius: AtsumeRadii.sm,
                  child: Container(
                    constraints: const BoxConstraints(minHeight: 48),
                    padding: const EdgeInsets.symmetric(
                      horizontal: 10,
                      vertical: 8,
                    ),
                    decoration: BoxDecoration(
                      borderRadius: AtsumeRadii.sm,
                      border: Border.all(color: colors.hairline),
                    ),
                    child: Text(
                      episode.title,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: textTheme.bodySmall?.copyWith(
                        fontSize: 12,
                        height: 1.35,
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

class _AnimeRow extends StatelessWidget {
  const _AnimeRow({
    required this.anime,
    required this.selected,
    required this.onTap,
  });

  final DanmakuAnime anime;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    return InkWell(
      onTap: onTap,
      borderRadius: AtsumeRadii.sm,
      child: Container(
        padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 8),
        decoration: BoxDecoration(
          border: Border(bottom: BorderSide(color: colors.hairline)),
        ),
        child: Row(
          children: <Widget>[
            SizedBox(
              width: 44,
              height: 60,
              child: ClipRRect(
                borderRadius: AtsumeRadii.xs,
                child: anime.coverUrl.isEmpty
                    ? ColoredBox(color: colors.hairline)
                    : AtsumeImage(
                        anime.coverUrl,
                        placeholder: ColoredBox(color: colors.hairline),
                        errorWidget: ColoredBox(color: colors.hairline),
                      ),
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  Text(
                    anime.title,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: textTheme.bodyMedium,
                  ),
                  const SizedBox(height: 3),
                  Text(
                    <String>[
                      if (anime.subtitle.isNotEmpty) anime.subtitle,
                      if (anime.year.isNotEmpty) anime.year,
                      if (anime.episodeCount > 0) '${anime.episodeCount} 集',
                    ].join(' · '),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: textTheme.bodySmall?.copyWith(color: colors.muted),
                  ),
                ],
              ),
            ),
            if (selected)
              Icon(Icons.check, size: 16, color: colors.accent)
            else
              Icon(Icons.chevron_right, size: 18, color: colors.muted),
          ],
        ),
      ),
    );
  }
}
