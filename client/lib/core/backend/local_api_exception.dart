/// 本地 Spring Boot 接口返回的业务错误或网络错误。
///
/// 页面只需要拿到可以直接展示的中文 [message]；[detail] 用于补充下一步建议，
/// [code] 是后端业务码，其中 [verificationRequiredCode] 表示需要人机验证。
class CatalogException implements Exception {
  const CatalogException(this.message, {this.detail, this.code});

  final String message;
  final String? detail;
  final int? code;

  /// 后端在详情/播放页检测到验证组件时返回这个业务码。
  bool get requiresVerification => code == verificationRequiredCode;

  static const int verificationRequiredCode = 40302;

  @override
  String toString() => message;
}
