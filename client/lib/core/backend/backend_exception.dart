/// 后端启动过程中的可预期错误。
///
/// [message] 面向用户，说明发生了什么；[detail] 面向排查，放原始输出或路径。
class BackendException implements Exception {
  const BackendException(this.message, {this.detail});

  final String message;
  final String? detail;

  @override
  String toString() => detail == null ? message : '$message\n$detail';
}
