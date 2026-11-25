/// 收藏分类：沿用 Kazumi 的三分法。
///
/// 存库值固定为 wish / watching / watched，界面只显示中文标签；
/// 未知值按「想看」兜底，避免历史数据让收藏从列表里消失。
enum FavoriteStatus {
  wish('wish', '想看'),
  watching('watching', '在看'),
  watched('watched', '看过');

  const FavoriteStatus(this.value, this.label);

  final String value;
  final String label;

  static FavoriteStatus fromValue(String? value) {
    final normalized = value?.trim().toLowerCase();
    return FavoriteStatus.values.firstWhere(
      (status) => status.value == normalized,
      orElse: () => FavoriteStatus.wish,
    );
  }
}
