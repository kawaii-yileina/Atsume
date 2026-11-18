import request from './request'

export interface Conversation {
  peerId: number
  peerName: string
  peerAvatar?: string
  lastContent: string
  lastTime?: string
  unreadCount: number
}

export interface PrivateMessage {
  id: number
  fromUserId: number
  toUserId: number
  content: string
  createTime?: string
  fromMe: boolean
}

export function listConversations() {
  return request.get<never, Conversation[]>('/message/conversations')
}

export function listMessages(peerId: number, limit = 100) {
  return request.get<never, PrivateMessage[]>(`/message/conversation/${peerId}`, {
    params: { limit },
  })
}

export function sendMessage(data: { toUserId: number; content: string }) {
  return request.post<never, PrivateMessage>('/message/send', data)
}

export function getUnreadMessageCount() {
  return request.get<never, number>('/message/unread-count')
}

export function markConversationRead(peerId: number, minId?: number, maxId?: number) {
  return request.post<never, boolean>(`/message/read/${peerId}`, null, {
    params: { minId, maxId },
  })
}


