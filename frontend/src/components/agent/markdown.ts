import { marked } from 'marked'
import DOMPurify from 'dompurify'

/**
 * AI 回答 Markdown 渲染（A4.3）
 *
 * AI 输出属于不可信内容：先转 Markdown，再用 DOMPurify 按白名单消毒后才允许进入 v-html。
 * 白名单刻意不含 img/iframe/script，避免回答里夹带外链追踪或脚本。
 */

const ALLOWED_TAGS = [
  'p', 'br', 'strong', 'em', 'del', 'code', 'pre', 'blockquote',
  'ul', 'ol', 'li', 'a', 'h1', 'h2', 'h3', 'h4', 'hr',
  'table', 'thead', 'tbody', 'tr', 'th', 'td', 'span',
]

// 链接统一新窗口打开，并阻断 opener 引用
DOMPurify.addHook('afterSanitizeAttributes', (node) => {
  if (node.tagName === 'A') {
    node.setAttribute('target', '_blank')
    node.setAttribute('rel', 'noopener noreferrer')
  }
})

/**
 * 渲染并清洗 AI 回答；渲染异常时返回空串（调用方回退为纯文本展示）
 */
export function renderMarkdown(text: string): string {
  if (!text) {
    return ''
  }
  try {
    const raw = marked.parse(text, { gfm: true, breaks: true, async: false }) as string
    return DOMPurify.sanitize(raw, {
      ALLOWED_TAGS,
      ALLOWED_ATTR: ['href', 'title', 'target', 'rel'],
    })
  } catch {
    return ''
  }
}
