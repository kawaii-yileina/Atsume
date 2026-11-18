"""提示词安全边界：把外部/用户可控内容包进不可信块，降低指令注入风险。"""

_CLOSE = "</untrusted>"


def wrap_untrusted(label: str, content: str | None) -> str:
    """用不可信边界包裹内容，并转义内容里伪造的结束标签。"""
    safe = (content or "").replace(_CLOSE, "<\\/untrusted>")
    return f'<untrusted label="{label}">\n{safe}\n{_CLOSE}'
