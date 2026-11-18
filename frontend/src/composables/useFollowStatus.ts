import { getFollowStatuses, type FollowStatus } from '../api/follow'

const cache = new Map<string, FollowStatus>()
const listeners = new Map<string, Array<(status: FollowStatus) => void>>()

let batchViewerId = 0
let batchIds = new Set<number>()
let scheduled = false

function cacheKey(viewerId: number, userId: number) {
  return `${viewerId}:${userId}`
}

function notify(viewerId: number, userId: number, status: FollowStatus) {
  const key = cacheKey(viewerId, userId)
  cache.set(key, status)
  listeners.get(key)?.forEach((listener) => listener(status))
  listeners.delete(key)
}

function scheduleBatch() {
  if (scheduled) return
  scheduled = true
  queueMicrotask(async () => {
    scheduled = false
    const viewerId = batchViewerId
    const userIds = [...batchIds]
    batchIds = new Set()
    if (!userIds.length) return
    try {
      const result = viewerId > 0 ? await getFollowStatuses(userIds) : {}
      for (const userId of userIds) {
        const status = result[String(userId)] || (userId === viewerId ? 'SELF' : 'NONE')
        notify(viewerId, userId, status)
      }
    } catch {
      for (const userId of userIds) {
        notify(viewerId, userId, userId === viewerId ? 'SELF' : 'NONE')
      }
    }
  })
}

export function getCachedFollowStatus(viewerId: number, userId: number) {
  return cache.get(cacheKey(viewerId, userId))
}

export function setCachedFollowStatus(viewerId: number, userId: number, status: FollowStatus) {
  cache.set(cacheKey(viewerId, userId), status)
}

export function ensureFollowStatus(viewerId: number, userId: number): Promise<FollowStatus> {
  const key = cacheKey(viewerId, userId)
  const cached = cache.get(key)
  if (cached) return Promise.resolve(cached)

  batchViewerId = viewerId
  batchIds.add(userId)
  scheduleBatch()

  return new Promise((resolve) => {
    const list = listeners.get(key) ?? []
    list.push(resolve)
    listeners.set(key, list)
  })
}
