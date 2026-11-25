/// 「我的」页的内容分类，收藏和观看记录共用。
///
/// 分类值直接作为接口参数传给后端，具体包含哪些 `content_type`
/// 由后端 `ContentCategoryEnum` 决定，两端只共享分类标识，避免规则漂移。
enum ContentCategory {
  all('', '全部'),
  drama('drama', '影视'),
  anime('anime', '番剧'),
  novel('novel', '小说'),
  comic('comic', '漫画'),
  gallery('gallery', '图集'),
  other('other', '其他');

  const ContentCategory(this.value, this.label);

  /// Alpha 阶段展示在「我的」筛选里的分类。
  ///
  /// 小说/漫画没有内置阅读器，入口先隐藏；历史数据仍可在「全部」里看到。
  static List<ContentCategory> get visible => values
      .where(
        (item) =>
            item != ContentCategory.novel && item != ContentCategory.comic,
      )
      .toList(growable: false);

  /// 接口参数值；空字符串表示全部，不传该参数。
  final String value;

  /// 展示用中文名。
  final String label;

  /// 下拉按钮上的文案；「全部」在按钮上写成「全部类型」更明确。
  String get menuLabel => this == ContentCategory.all ? '全部类型' : label;

  bool get isAll => this == ContentCategory.all;
}
