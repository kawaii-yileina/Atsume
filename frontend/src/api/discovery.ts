import request from './request'

/** 发掘池卡片 */
export interface DiscoveryItem {
  id: number
  searchType: string
  title: string
  coverUrl?: string
  detailUrl?: string
  source?: string
  tags?: string[]
  createTime?: string
}

/** 我的发掘 Feed（pending 状态） */
export function getDiscoveryFeed(limit = 20) {
  return request.get<never, DiscoveryItem[]>('/discovery/feed', { params: { limit } })
}

/** 喜欢/不喜欢反馈：回写口味画像，反馈后条目移出 Feed */
export function feedbackDiscovery(id: number, action: 'like' | 'dislike') {
  return request.post<never, boolean>(`/discovery/${id}/feedback`, null, { params: { action } })
}
