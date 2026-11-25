/// 把人数压成“1.2 万”这种紧凑写法，避免评分区的数字过长。
String formatCompactCount(int value) {
  if (value >= 10000) {
    return '${(value / 10000).toStringAsFixed(1)} 万';
  }
  return '$value';
}

/// Bangumi 吐槽时间只显示到日期；0 表示接口没有给时间。
String formatCommentDate(int epochSeconds) {
  if (epochSeconds <= 0) {
    return '';
  }
  final date = DateTime.fromMillisecondsSinceEpoch(epochSeconds * 1000);
  String two(int value) => value.toString().padLeft(2, '0');
  return '${date.year}-${two(date.month)}-${two(date.day)}';
}
