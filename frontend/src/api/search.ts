import request from './request'
import type { PageResult, UserVO } from './user'

/** 网页搜索结果（多引擎聚合） */
export interface WebResult {
  title: string
  snippet: string
  url: string
  source: string
  /** 以下字段仅 AI 重排结果携带 */
  relevance?: number
  adRisk?: number
  intentMatch?: number
  pageQuality?: number
  score?: number
  reason?: string
  risk?: string
}

/** AI 重排级别：META 只用标题摘要，CONTENT 额外抓取正文 */
export type RerankLevel = 'META' | 'CONTENT'

/** AI 重排后的网页条目 */
export interface WebRerankItem extends WebResult {
  relevance: number
  adRisk: number
  intentMatch: number
  pageQuality: number
  score: number
  reason: string
  risk?: string
}

export interface WebRerankResponse {
  items: WebRerankItem[]
  degraded: boolean
  candidateCount: number
  contentFetched: number
  model: string
  challenges?: import('./captcha').CaptchaChallenge[]
}

/** 图片结果 */
export interface Picture {
  title: string
  url: string
}

/** 统一筛选维度（仅脚本源生效） */
export interface SearchFilters {
  tagsInclude?: string[]
  tagsExclude?: string[]
  rating?: string
  minWidth?: number
  minHeight?: number
  mediaType?: string
  author?: string
  dateFrom?: string
  dateTo?: string
  sort?: string
}

/** 是否存在任一有效筛选 */
export function hasActiveFilters(filters?: SearchFilters): boolean {
  if (!filters) return false
  return Boolean(
    filters.tagsInclude?.length ||
      filters.tagsExclude?.length ||
      filters.rating ||
      filters.minWidth ||
      filters.minHeight ||
      filters.mediaType ||
      filters.author ||
      filters.dateFrom ||
      filters.dateTo ||
      filters.sort,
  )
}

/** 聚合搜索请求 */
export interface SearchRequest {
  searchText: string
  type?: string
  current?: number
  pageSize?: number
  /** 脚本源筛选（脚本名列表）；为空表示不筛选 */
  sources?: string[]
  /** 统一筛选维度；为空表示不筛选 */
  filters?: SearchFilters
}

/** 可选来源项（搜索源筛选用） */
export interface SearchSourceOption {
  name: string
  displayName: string
}

/** 来源健康状态（A4.2 源健康分降级展示） */
export interface SourceHealth {
  type: string
  name: string
  displayName: string
  score: number
  status: 'DEGRADED' | 'UNAVAILABLE'
  failureCount: number
}

/** 搜索质量信息（A4.2） */
export interface SearchQuality {
  duplicateRemoved: number
  deadLinkRemoved: number
  degradedSources: SourceHealth[]
}

/** 搜索历史条目 */
export interface SearchHistoryItem {
  id: number
  keyword: string
  createTime?: string
  updateTime?: string
}

/** 热词 / 相关搜索词 */
export interface HotKeyword {
  keyword: string
  count: number
}

/** 聚合搜索结果（四源分区） */
export interface SearchVO {
  webList?: WebResult[]
  postList?: import('./post').PostVO[]
  userList?: UserVO[]
  pictureList?: Picture[]
  workList?: import('./work').WorkItem[]
  dataList?: unknown[]
  /** 渐进式总数（爬虫/脚本源为估算值：足以驱动分页器翻页） */
  total?: number
  /** 本页已收藏内容键（"类型:键" 复合格式；未登录为空）——后端一次 SQL 回填，前端零逐卡片请求 */
  favoritedKeys?: string[]
  /** 结果质量信息（A4.2）：去重/死链条数与被降级来源 */
  quality?: SearchQuality
  /** 需要用户手动完成的验证码挑战 */
  challenges?: import('./captcha').CaptchaChallenge[]
}

/** 全源聚合搜索 */
export function searchAll(data: SearchRequest) {
  return request.post<never, SearchVO>('/search/all', data)
}

/** 分类深度搜索 */
export function searchByType(data: SearchRequest) {
  return request.post<never, SearchVO>('/search/type', data)
}

/** 网页 AI 重排；用户主动点击后调用 */
export function rerankSearch(data: {
  searchText: string
  current?: number
  level?: RerankLevel
  sources?: string[]
  filters?: SearchFilters
}) {
  return request.post<never, WebRerankResponse>('/search/rerank', data, {
    timeout: 150000,
  })
}

/** 列出某类型下的可选来源（搜索源筛选用） */
export function getSearchSources(type: string) {
  return request.get<never, SearchSourceOption[]>('/search/sources', { params: { type } })
}

/** 图片分页搜索 */
export function searchPictures(params: { searchText: string; current: number; pageSize: number }) {
  return request.get<never, PageResult<Picture>>('/picture/search/page', { params })
}

/** 网页结果分页搜索 */
export function searchWeb(params: { searchText: string; current: number; pageSize: number }) {
  return request.get<never, PageResult<WebResult>>('/web/search/page', { params })
}

/** 已注册数据源类型（管理端展示） */
export function listRegisteredTypes() {
  return request.get<never, string[]>('/sync/status')
}

// ---------- 搜索历史与热词（需求 R10） ----------

/** 我的搜索历史（需登录） */
export function getSearchHistory(limit = 10) {
  return request.get<never, SearchHistoryItem[]>('/search/history', { params: { limit } })
}

/** 删除单条历史（需登录） */
export function deleteSearchHistory(id: number) {
  return request.delete<never, boolean>(`/search/history/${id}`)
}

/** 清空我的搜索历史（需登录） */
export function clearSearchHistory() {
  return request.delete<never, number>('/search/history')
}

/** 全站热搜词（公开） */
export function getHotKeywords(limit = 8) {
  return request.get<never, HotKeyword[]>('/search/hot', { params: { limit } })
}

/** 相关搜索词（公开） */
export function getSearchSuggestions(q: string, limit = 6) {
  return request.get<never, HotKeyword[]>('/search/suggest', { params: { q, limit } })
}
