import request from './request'

/** 订阅条目（newCount > 0 即显示红点） */
export interface SubscriptionVO {
  id: number
  searchType: string
  keyword: string
  newCount: number
  lastSyncTime?: string
}

/** 新增订阅（album/illustration/picture/web） */
export function addSubscription(data: { searchType: string; keyword: string }) {
  return request.post<never, number>('/subscription/add', data)
}

/** 我的订阅列表 */
export function listSubscriptions() {
  return request.get<never, SubscriptionVO[]>('/subscription/my/list')
}

/** 删除订阅 */
export function removeSubscription(id: number) {
  return request.delete<never, boolean>(`/subscription/${id}`)
}

/** 标记已读（红点清零） */
export function markSubscriptionRead(id: number) {
  return request.post<never, boolean>(`/subscription/${id}/read`)
}

/** 立即检查一次 */
export function checkSubscription(id: number) {
  return request.post<never, SubscriptionVO>(`/subscription/${id}/check`)
}

/** 未读订阅数（导航红点） */
export function getUnreadCount() {
  return request.get<never, number>('/subscription/unread-count')
}
