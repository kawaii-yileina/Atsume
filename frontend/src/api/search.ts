import request from './request'
import type { PageResult, UserVO } from './user'

/** 网页搜索结果（多引擎聚合） */
export interface WebResult {
  title: string
  snippet: string
  url: string
  source: string
}

/** 图片结果 */
export interface Picture {
  title: string
  url: string
}

/** 聚合搜索请求 */
export interface SearchRequest {
  searchText: string
  type?: string
  current?: number
  pageSize?: number
}

/** 聚合搜索结果（四源分区） */
export interface SearchVO {
  webList?: WebResult[]
  postList?: import('./post').PostVO[]
  userList?: UserVO[]
  pictureList?: Picture[]
  dataList?: unknown[]
  /** 渐进式总数（爬虫/脚本源为估算值：足以驱动分页器翻页） */
  total?: number
  /** 本页已收藏内容键（"类型:键" 复合格式；未登录为空）——后端一次 SQL 回填，前端零逐卡片请求 */
  favoritedKeys?: string[]
}

/** 全源聚合搜索 */
export function searchAll(data: SearchRequest) {
  return request.post<never, SearchVO>('/search/all', data)
}

/** 分类深度搜索 */
export function searchByType(data: SearchRequest) {
  return request.post<never, SearchVO>('/search/type', data)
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
