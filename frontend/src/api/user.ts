import request from './request'

/** 用户展示 VO（与后端 UserVO 对齐） */
export interface UserVO {
  id: number
  userName?: string
  userAvatar?: string
  userProfile?: string
  userRole?: string
  createTime?: string
}

/** 登录用户 VO（Session 脱敏视图） */
export interface LoginUserVO {
  id: number
  userAccount?: string
  userName?: string
  userAvatar?: string
  userProfile?: string
  userRole?: string
  createTime?: string
}

/** 分页结构（与后端 IPage 对齐） */
export interface PageResult<T> {
  records: T[]
  total: number
  current: number
  pageSize: number
}

export function register(data: { userAccount: string; userPassword: string; checkPassword: string }) {
  return request.post<never, number>('/user/register', data)
}

export function login(data: { userAccount: string; userPassword: string }) {
  return request.post<never, LoginUserVO>('/user/login', data)
}

/** GitHub OAuth：code 换登录态 */
export function githubLogin(code: string) {
  return request.get<never, LoginUserVO>('/user/github/login/callback', { params: { code } })
}

export function logout() {
  return request.post<never, boolean>('/user/logout')
}

export function getCurrentUser() {
  return request.get<never, LoginUserVO | null>('/user/current')
}

export function searchUsers(data: { userName?: string; current: number; pageSize: number }) {
  return request.post<never, PageResult<UserVO>>('/user/search', data)
}

/** 用户公开主页信息（脱敏） */
export function getUserById(userId: number) {
  return request.get<never, UserVO>('/user/get/vo', { params: { userId } })
}
