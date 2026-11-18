import { computed } from 'vue'
import type { LocationQuery } from 'vue-router'
import { hasActiveFilters, type SearchFilters } from '../api/search'

/**
 * 搜索状态组合式函数：URL query 为唯一事实源（编码要求 §5.4）
 * 所有读取/回写都经过本模块，组件禁止用局部变量保存关键词/Tab/页码/筛选条件
 */
export interface SearchState {
  keyword: string
  type: string
  page: number
  /** 脚本源筛选（脚本名列表）；空表示不筛选 */
  sources: string[]
  /** 标题再筛选（多关键字，前端）；空表示不筛选 */
  title: string
  /** 统一筛选维度（脚本源，服务端透传）；空对象表示不筛选 */
  filters: SearchFilters
}

/** 从路由 query 解析搜索状态（兼容缺省值） */
export function parseSearchState(query: LocationQuery): SearchState {
  const keyword = typeof query.q === 'string' ? query.q : ''
  const type = typeof query.type === 'string' ? query.type : ''
  const page = Number.parseInt(typeof query.page === 'string' ? query.page : '1', 10)
  const sources =
    typeof query.sources === 'string' && query.sources
      ? query.sources.split(',').map((s) => s.trim()).filter(Boolean)
      : []
  const title = typeof query.title === 'string' ? query.title : ''
  return {
    keyword,
    type,
    page: Number.isFinite(page) && page > 0 ? page : 1,
    sources,
    title,
    filters: parseFilters(query.filters),
  }
}

/** 解析 URL 中的 filters JSON；非法字段丢弃，避免坏链接或手改参数打崩页面 */
function parseFilters(raw: unknown): SearchFilters {
  if (typeof raw !== 'string' || !raw) return {}
  try {
    const value = JSON.parse(raw) as unknown
    if (!value || typeof value !== 'object' || Array.isArray(value)) return {}
    const source = value as Record<string, unknown>
    const filters: SearchFilters = {}
    const tagsInclude = stringList(source.tagsInclude)
    const tagsExclude = stringList(source.tagsExclude)
    if (tagsInclude.length) filters.tagsInclude = tagsInclude
    if (tagsExclude.length) filters.tagsExclude = tagsExclude
    const rating = stringValue(source.rating)
    const mediaType = stringValue(source.mediaType)
    const author = stringValue(source.author)
    const dateFrom = stringValue(source.dateFrom)
    const dateTo = stringValue(source.dateTo)
    const sort = stringValue(source.sort)
    if (rating) filters.rating = rating
    if (mediaType) filters.mediaType = mediaType
    if (author) filters.author = author
    if (dateFrom) filters.dateFrom = dateFrom
    if (dateTo) filters.dateTo = dateTo
    if (sort) filters.sort = sort
    const minWidth = positiveNumber(source.minWidth)
    const minHeight = positiveNumber(source.minHeight)
    if (minWidth) filters.minWidth = minWidth
    if (minHeight) filters.minHeight = minHeight
    return filters
  } catch {
    return {}
  }
}

function stringList(value: unknown): string[] {
  if (!Array.isArray(value)) return []
  return value.filter((item): item is string => typeof item === 'string' && Boolean(item.trim()))
}

function stringValue(value: unknown): string | undefined {
  return typeof value === 'string' && value.trim() ? value.trim() : undefined
}

function positiveNumber(value: unknown): number | undefined {
  return typeof value === 'number' && Number.isFinite(value) && value > 0 ? value : undefined
}

/** 构造回写 URL 的 query 对象（空值不写入，保持 URL 简洁） */
export function toQuery(state: SearchState): Record<string, string> {
  const query: Record<string, string> = { q: state.keyword }
  if (state.type) query.type = state.type
  if (state.page > 1) query.page = String(state.page)
  if (state.sources?.length) query.sources = state.sources.join(',')
  if (state.title) query.title = state.title
  if (hasActiveFilters(state.filters)) query.filters = JSON.stringify(state.filters)
  return query
}

/** 搜索状态变更后回写 URL 的标准动作（router.replace 由调用方注入） */
export function pushSearchState(
  replace: (path: string) => void,
  state: SearchState,
) {
  const query = toQuery(state)
  const qs = new URLSearchParams(query).toString()
  replace(`/search?${qs}`)
}

/** 当前 Tab 是否为聚合态 */
export function isAggregate(state: SearchState) {
  return computed(() => state.type === '')
}
