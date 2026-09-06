import { computed } from 'vue'
import type { LocationQuery } from 'vue-router'

/**
 * 搜索状态组合式函数：URL query 为唯一事实源（编码要求 §5.4）
 * 所有读取/回写都经过本模块，组件禁止用局部变量保存关键词/Tab/页码
 */
export interface SearchState {
  keyword: string
  type: string
  page: number
}

/** 从路由 query 解析搜索状态（兼容缺省值） */
export function parseSearchState(query: LocationQuery): SearchState {
  const keyword = typeof query.q === 'string' ? query.q : ''
  const type = typeof query.type === 'string' ? query.type : ''
  const page = Number.parseInt(typeof query.page === 'string' ? query.page : '1', 10)
  return { keyword, type, page: Number.isFinite(page) && page > 0 ? page : 1 }
}

/** 构造回写 URL 的 query 对象（空值不写入，保持 URL 简洁） */
export function toQuery(state: SearchState): Record<string, string> {
  const query: Record<string, string> = { q: state.keyword }
  if (state.type) query.type = state.type
  if (state.page > 1) query.page = String(state.page)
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
