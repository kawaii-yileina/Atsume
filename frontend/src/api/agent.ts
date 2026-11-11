import request from './request'
import type { UserVO } from './user'

/** Agent 对话响应（结构化结果块直连现有卡片组件） */
export interface AgentChatResponse {
  mode: 'ai' | 'fallback'
  reply: string
  resultBlocks: ResultBlock[]
}

export interface ResultBlock {
  type: string
  items: unknown[]
}

export interface AgentSessionVO {
  sessionKey: string
  title?: string
  updateTime?: string
}

export interface ChatMessageItem {
  role: 'user' | 'ai'
  content: string
  createTime: string
  /** AI 消息附带结果块（历史加载时由调用方解析为对象数组） */
  blocks?: ResultBlock[] | null
}

export function agentChat(sessionId: string, message: string) {
  return request.post<never, AgentChatResponse>('/agent/chat', { sessionId, message })
}

/**
 * 流式对话（SSE，fetch + ReadableStream）
 * 事件：delta 增量文本 / tool 工具提示 / done 完整响应 / error 错误文本
 */
export async function streamAgentChat(
  sessionId: string,
  message: string,
  handlers: {
    onDelta: (text: string) => void
    onTool?: (toolName: string) => void
    onDone: (response: AgentChatResponse) => void
    onError?: (message: string) => void
  },
  signal?: AbortSignal,
): Promise<void> {
  const response = await fetch('/api/agent/chat/stream', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    credentials: 'include',
    signal,
    body: JSON.stringify({ sessionId, message }),
  })
  if (!response.ok || !response.body) {
    handlers.onError?.('网络异常，请稍后重试')
    return
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  // SSE 事件缓冲（一个事件 = event 行 + 若干 data 行，以空行分隔）
  let buffer = ''

  const dispatch = (eventName: string, dataLines: string[]) => {
    const data = dataLines.join('\n')
    if (eventName === 'delta') {
      handlers.onDelta(data)
    } else if (eventName === 'tool') {
      handlers.onTool?.(data)
    } else if (eventName === 'done') {
      try {
        handlers.onDone(JSON.parse(data) as AgentChatResponse)
      } catch {
        handlers.onError?.('响应解析失败')
      }
    } else if (eventName === 'error') {
      handlers.onError?.(data)
    }
  }

  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })

    // 按空行切分完整事件
    let sepIndex: number
    while ((sepIndex = buffer.indexOf('\n\n')) >= 0) {
      const rawEvent = buffer.slice(0, sepIndex)
      buffer = buffer.slice(sepIndex + 2)
      let eventName = 'message'
      const dataLines: string[] = []
      for (const line of rawEvent.split('\n')) {
        if (line.startsWith('event:')) {
          eventName = line.slice(6).trim()
        } else if (line.startsWith('data:')) {
          dataLines.push(line.slice(5).replace(/^ /, ''))
        }
      }
      dispatch(eventName, dataLines)
    }
  }
}

export function listAgentSessions() {
  return request.get<never, AgentSessionVO[]>('/agent/sessions')
}

export function listAgentMessages(sessionKey: string) {
  return request.get<never, ChatMessageItem[]>(`/agent/session/${sessionKey}/messages`)
}

export function deleteAgentSession(sessionKey: string) {
  return request.delete<never, boolean>(`/agent/session/${sessionKey}`)
}

/** 跨源收藏 */
export interface FavoriteAddData {
  contentType: string
  source: string
  contentKey: string
  title: string
  coverUrl?: string
  detailUrl?: string
  tags?: string[]
}

export function addFavorite(data: FavoriteAddData) {
  return request.post<never, number>('/favorite/add', data)
}

/** 是否已收藏（单条回显；仅兜底用，正常走 store 批量） */
export function checkFavorite(params: { contentType: string; contentKey: string }) {
  return request.get<never, boolean>('/favorite/exists', { params })
}

/** 批量查询收藏状态：返回命中的 "类型:键" 复合键列表（一次 IO 回显整页） */
export function existsBatch(items: { contentType: string; contentKey: string }[]) {
  return request.post<never, string[]>('/favorite/exists/batch', { items })
}

/** 收藏开关：未收藏则收藏（true），已收藏则取消（false） */
export function toggleFavorite(data: FavoriteAddData) {
  return request.post<never, boolean>('/favorite/toggle', data)
}

export function removeFavorite(id: number) {
  return request.delete<never, boolean>(`/favorite/${id}`)
}

export function listMyFavorites(current: number, pageSize: number, contentType?: string) {
  return request.get<never, PageResult & { records: FavoriteItemVO[] }>('/favorite/my/list', {
    params: { current, pageSize, contentType: contentType || undefined },
  })
}

export interface FavoriteItemVO {
  id: number
  contentType: string
  source: string
  contentKey: string
  title: string
  coverUrl?: string
  detailUrl?: string
  tags?: string[]
  createTime?: string
}

export interface PageResult {
  records: never[]
  total: number
  current: number
  pageSize: number
}

export type { UserVO }
