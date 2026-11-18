import request from './request'

export type WorkContentType = 'novel' | 'comic' | 'anime' | 'drama'

export interface WorkSource {
  sourceName: string
  scriptName?: string
  sourceUrl?: string
  detailUrl: string
  latestUnit?: string
  totalUnits?: number
  updatedAt?: string
  available?: boolean
  latencyMs?: number
  probeMessage?: string
}

export interface WorkItem {
  contentType: WorkContentType
  title: string
  originalTitle?: string
  coverUrl?: string
  description?: string
  author?: string
  artist?: string
  tags?: string[]
  status?: string
  year?: number
  region?: string
  language?: string
  totalUnits?: number
  latestUnit?: string
  updatedAt?: string
  sourceName?: string
  sourceUrl?: string
  detailUrl: string
  sources?: WorkSource[]
  attributes?: Record<string, unknown>
}

export interface WorkUnit {
  type?: 'CHAPTER' | 'VOLUME' | 'EPISODE' | 'SEASON' | string
  index?: number
  title: string
  url?: string
  publishedAt?: string
  parentIndex?: number
}

export interface WorkResource {
  kind?: 'READ' | 'WATCH' | 'IMAGE' | 'DOWNLOAD' | string
  url: string
  language?: string
  quality?: string
  official?: boolean
}

export interface AnimeComment {
  userName: string
  avatarUrl?: string
  rate: number
  comment: string
  updatedAt?: number
}

export interface AnimeMeta {
  bangumiId: number
  name: string
  nameCn: string
  summary: string
  coverUrl?: string
  score: number
  rank: number
  votes: number
  tags: string[]
  airDate?: string
  totalEpisodes?: number
  comments: AnimeComment[]
}

export interface WorkDetail {
  summary: WorkItem
  units: WorkUnit[]
  resources: WorkResource[]
  animeMeta?: AnimeMeta | null
}

export interface WorkSourceStreamEvent {
  stage: 'DISCOVERED' | 'READY' | 'FAILED'
  sourceName: string
  scriptName?: string
  sourceUrl?: string
  detailUrl: string
  available?: boolean
  latencyMs?: number
  message?: string
  units?: WorkUnit[]
  resources?: WorkResource[]
}

export interface DanmakuComment {
  time: number
  mode: number
  color: number
  content: string
}

export interface DanmakuResult {
  enabled: boolean
  message: string
  comments: DanmakuComment[]
}

export function getWorkDetail(url: string, title?: string, type?: string) {
  return request.get<never, WorkDetail>('/work/detail', { params: { url, title, type } })
}

export function getAnimeMeta(title: string) {
  return request.get<never, AnimeMeta | null>('/work/anime/meta', {
    params: { title },
    timeout: 30000,
  })
}

export async function streamWorkSources(
  title: string,
  type: string,
  onEvent: (event: WorkSourceStreamEvent) => void,
  signal?: AbortSignal,
) {
  const headers: Record<string, string> = { Accept: 'text/event-stream' }
  const params = new URLSearchParams({ title, type })
  const response = await fetch(`/api/work/sources/stream?${params}`, {
    headers,
    credentials: 'include',
    signal,
  })
  if (!response.ok) {
    throw new Error(`source stream failed: ${response.status}`)
  }
  if (!response.body) {
    throw new Error('source stream unavailable')
  }
  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    let boundary = buffer.indexOf('\n\n')
    while (boundary >= 0) {
      const chunk = buffer.slice(0, boundary)
      buffer = buffer.slice(boundary + 2)
      const data = chunk
        .split(/\r?\n/)
        .filter((line) => line.startsWith('data:'))
        .map((line) => line.slice(5).trimStart())
        .join('\n')
      if (data) onEvent(JSON.parse(data) as WorkSourceStreamEvent)
      boundary = buffer.indexOf('\n\n')
    }
  }
}

export function getDanmaku(title: string, episode: number, bangumiId?: number) {
  return request.get<never, DanmakuResult>('/work/danmaku', {
    params: { title, episode, bangumiId },
    timeout: 30000,
  })
}

export interface WatchProgress {
  id: number
  contentType: WorkContentType | string
  contentKey: string
  title: string
  coverUrl?: string
  detailUrl?: string
  sourceName?: string
  unitIndex?: number
  unitTitle?: string
  unitUrl?: string
  positionSeconds: number
  durationSeconds: number
  updateTime?: string
}

export interface WatchProgressSave {
  contentType: string
  contentKey: string
  title: string
  coverUrl?: string
  detailUrl?: string
  sourceName?: string
  unitIndex?: number
  unitTitle?: string
  unitUrl?: string
  positionSeconds?: number
  durationSeconds?: number
}

export function saveWorkProgress(data: WatchProgressSave) {
  return request.put<never, boolean>('/work/progress', data)
}

export function getWorkProgress(contentType: string, contentKey: string) {
  return request.get<never, WatchProgress | null>('/work/progress', {
    params: { contentType, contentKey },
  })
}

export function listWorkProgress(current: number, pageSize: number) {
  return request.get<never, { records: WatchProgress[]; total: number; current: number; pageSize: number }>(
    '/work/progress/list',
    { params: { current, pageSize } },
  )
}

export function deleteWorkProgress(id: number) {
  return request.delete<never, boolean>(`/work/progress/${id}`)
}
