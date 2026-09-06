import request from './request'
import type { PageResult } from './user'

/** 帖子 VO */
export interface PostVO {
  id: number
  title: string
  content: string
  tags: string[]
  userId: number
  userName?: string
  userAvatar?: string
  thumbCount: number
  favourCount: number
  createTime?: string
}

export interface PostEditData {
  id?: number
  title: string
  content: string
  tags?: string[]
}

export function addPost(data: PostEditData) {
  return request.post<never, number>('/post/add', data)
}

export function updatePost(data: PostEditData) {
  return request.post<never, boolean>('/post/update', data)
}

export function deletePost(id: number) {
  return request.post<never, boolean>('/post/delete', { id })
}

export function getPostById(postId: number) {
  return request.get<never, PostVO>('/post/get/vo', { params: { postId } })
}

/** ES 全文检索帖子 */
export function searchPostPage(data: { searchText?: string; current: number; pageSize: number }) {
  return request.post<never, PageResult<PostVO>>('/post/search/page/vo', data)
}

/** 我的帖子 */
export function listMyPosts(current: number, pageSize: number) {
  return request.get<never, PageResult<PostVO>>('/post/my/list/page/vo', {
    params: { current, pageSize },
  })
}

/** 按作者分页查询帖子（公开） */
export function listPostsByUser(userId: number, current = 1, pageSize = 10) {
  return request.post<never, PageResult<PostVO>>('/post/list/page/vo', {
    userId,
    current,
    pageSize,
  })
}

export function thumbPost(postId: number) {
  return request.post<never, boolean>('/post/thumb/do', { postId })
}

export function favourPost(postId: number) {
  return request.post<never, boolean>('/post/favour/do', { postId })
}

/** 我的收藏 */
export function listMyFavour(current: number, pageSize: number) {
  return request.get<never, PageResult<PostVO>>('/post/favour/my/list', {
    params: { current, pageSize },
  })
}

/** 管理端全量分页 */
export function listPostsAdmin(data: { current: number; pageSize: number; title?: string }) {
  return request.post<never, PageResult<PostVO>>('/post/list/page', data)
}
