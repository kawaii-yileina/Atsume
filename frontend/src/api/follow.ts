import request from './request'
import type { PageResult } from './user'

export type FollowStatus = 'NONE' | 'FOLLOWING' | 'MUTUAL' | 'FOLLOWER' | 'SELF'

export interface FollowUser {
  userId: number
  userName: string
  userAvatar?: string
  userProfile?: string
  followTime?: string
  status: FollowStatus
}

export interface FollowStatusResult {
  status: FollowStatus
}

export interface FollowStats {
  followingCount: number
  followerCount: number
}

export function getFollowStats(userId: number) {
  return request.get<never, FollowStats>('/follow/stats', { params: { userId } })
}

export function listFollowing(userId: number, page = 1, pageSize = 20) {
  return request.get<never, PageResult<FollowUser>>('/follow/following', {
    params: { userId, page, pageSize },
  })
}

export function listFollowers(userId: number, page = 1, pageSize = 20) {
  return request.get<never, PageResult<FollowUser>>('/follow/followers', {
    params: { userId, page, pageSize },
  })
}

export function getFollowStatus(userId: number) {
  return request.get<never, FollowStatusResult>('/follow/status', { params: { userId } })
}

export function getFollowStatuses(userIds: number[]) {
  return request.post<never, Record<string, FollowStatus>>('/follow/statuses', userIds)
}

export function followUser(userId: number) {
  return request.post<never, boolean>(`/follow/${userId}`)
}

export function unfollowUser(userId: number) {
  return request.post<never, boolean>(`/follow/unfollow/${userId}`)
}
