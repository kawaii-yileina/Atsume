import DOMPurify from 'dompurify'
import { marked } from 'marked'

const ALLOWED_TAGS = [
  'p', 'br', 'strong', 'em', 'u', 's', 'del', 'code', 'pre', 'blockquote',
  'ul', 'ol', 'li', 'a', 'h1', 'h2', 'h3', 'h4', 'hr',
  'table', 'thead', 'tbody', 'tr', 'th', 'td',
  'img', 'video', 'audio', 'source',
]

const ALLOWED_ATTR = [
  'href', 'title', 'target', 'rel', 'src', 'alt', 'width', 'height',
  'controls', 'poster', 'preload', 'type', 'colspan', 'rowspan',
]

DOMPurify.addHook('afterSanitizeAttributes', (node) => {
  if (node.tagName === 'A') {
    node.setAttribute('target', '_blank')
    node.setAttribute('rel', 'noopener noreferrer')
  }
})

/**
 * 新帖子存 HTML，旧帖子可能是 Markdown，两种格式都先清洗再进入 v-html。
 */
export function sanitizePostHtml(content: string): string {
  if (!content) return ''
  try {
    const hasHtml = /<\/?[a-z][\s\S]*>/i.test(content)
    const raw = hasHtml ? content : (marked.parse(content) as string)
    return DOMPurify.sanitize(raw, {
      ALLOWED_TAGS,
      ALLOWED_ATTR,
    })
  } catch {
    return ''
  }
}

export function postPlainText(content: string): string {
  if (!content) return ''
  const container = document.createElement('div')
  container.innerHTML = sanitizePostHtml(content)
  return container.textContent?.replace(/\s+/g, ' ').trim() ?? ''
}
