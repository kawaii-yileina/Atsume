import 'package:flutter_test/flutter_test.dart';
import 'package:atsume/features/studio/data/script_transfer_service.dart';

void main() {
  test('从 atsume-script 元数据解析脚本名', () {
    const content = '''
/* atsume-script
{"name":"demo","searchType":"anime","displayName":"示例"}
*/
function search() { return { items: [] }; }
''';
    expect(parseScriptName(content), 'demo');
  });

  test('元数据缺失或 JSON 非法时返回 null', () {
    expect(parseScriptName('function search() {}'), isNull);
    expect(parseScriptName('/* atsume-script {bad json} */'), isNull);
    expect(parseScriptName('/* atsume-script {"name":""} */'), isNull);
  });

  test('导出文件名会去掉路径分隔符和 Windows 非法字符', () {
    expect(scriptFileName('demo'), 'demo.js');
    expect(scriptFileName('a/b:c'), 'a_b_c.js');
    expect(scriptFileName('   '), 'script.js');
  });

  test('导出路径按目录和脚本名拼接', () {
    final path = scriptPathInDirectory('scripts', 'demo');
    expect(path, endsWith('demo.js'));
    expect(path, contains('scripts'));
  });
}
