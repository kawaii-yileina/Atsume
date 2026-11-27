/// 日志脱敏。
///
/// 日志会被用户复制进 Issue 或诊断包，必须先把凭据类字段处理掉。
/// 这里只做“按字段名替换值”和常见 Key 形态匹配，不尝试识别所有敏感内容；
/// 真正的原则是调用方不要把 Cookie、Token、API Key 原样拼进日志。
library;

/// 请求头类的凭据：值可能包含空格（如 Bearer xxx），整段替换。
final RegExp _credentialHeader = RegExp(
  r'(authorization|cookie|set-cookie)\s*[:=]\s*[^\r\n]*',
  caseSensitive: false,
);

/// 常见凭据字段：字段名保留，值替换为 ***。
/// Dart 的 RegExp 不支持行内 (?i)，大小写不敏感由 caseSensitive 参数控制。
/// 值里排除 &，避免把 URL 查询串后面的正常参数一起吞掉。
///
/// 名单覆盖 CDN / 对象存储常见的签名参数（sign/sig/expires/ticket）、
/// 会话类参数（session/jwt/auth）以及业务 API 的 key/token，
/// 这些字段经常以 URL 查询参数的形式出现在日志里。
final RegExp _credentialField = RegExp(
  r'''(x-api-key|api[-_]?key|access[-_]?token|refresh[-_]?token|token|password|secret|credential|session[-_]?id|session|jwt|auth|ticket|sign|sig|expires)("?\s*[:=]\s*)("?)([^"'\s&,;]{2,})''',
  caseSensitive: false,
);

/// OpenAI 等服务的 Key 形态，避免只靠字段名漏掉。
final RegExp _skKey = RegExp(r'\bsk-[A-Za-z0-9_\-]{8,}');

/// GitHub Token 形态。
final RegExp _githubToken = RegExp(r'\bgh[pousr]_[A-Za-z0-9]{20,}');

/// Google API Key 形态。
final RegExp _googleKey = RegExp(r'\bAIza[0-9A-Za-z_\-]{20,}');

/// 把日志文本中的凭据替换为 ***。
///
/// 保留字段名是为了排查时知道“这里有一个 Cookie”，而不是整行消失。
String redactSensitive(String input) {
  var result = input.replaceAllMapped(
    _credentialHeader,
    (match) => '${match.group(1)}: ***',
  );
  result = result.replaceAllMapped(_credentialField, (match) {
    final name = match.group(1) ?? '';
    final separator = match.group(2) ?? '';
    final quote = match.group(3) ?? '';
    return '$name$separator$quote***';
  });
  result = result.replaceAll(_skKey, 'sk-***');
  result = result.replaceAll(_githubToken, 'gh-***');
  result = result.replaceAll(_googleKey, 'AIza***');
  return result;
}
