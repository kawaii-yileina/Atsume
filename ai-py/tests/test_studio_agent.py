from app.studio.agent import extract_script, parse_meta, static_check


def test_extract_script_from_code_block():
    raw = "说明\n```js\nfunction search() { return {items: []}; }\n```"
    assert extract_script(raw) == "function search() { return {items: []}; }"


def test_static_check_requires_detail_for_anime():
    content = """
/* nexus-script
{"name":"demo","searchType":"anime","allowedHosts":["example.com"]}
*/
function search(keyword, page, opts) { return { items: [] }; }
"""
    ok, problems, meta = static_check(content)
    assert not ok
    assert meta["searchType"] == "anime"
    assert any("detail" in item for item in problems)


def test_static_check_accepts_anime_with_detail():
    content = """
/* nexus-script
{"name":"demo","searchType":"anime","allowedHosts":["example.com"]}
*/
function search(keyword, page, opts) { return { items: [] }; }
function detail(url) {
  return { units: [{ type: 'EPISODE', title: '第1集', url: 'https://example.com/1.m3u8' }] };
}
"""
    ok, problems, meta = static_check(content)
    assert meta is not None
    assert ok, problems
