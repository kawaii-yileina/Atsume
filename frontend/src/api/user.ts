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
  email?: string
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

export function register(data: {
  userAccount: string
  userPassword: string
  checkPassword: string
  email: string
  emailCode: string
}) {
  return request.post<never, number>('/user/register', data)
}

export function login(data: { userAccount: string; userPassword: string }) {
  return request.post<never, LoginUserVO>('/user/login', data)
}

export function sendEmailCode(data: { email: string; purpose: 'REGISTER' | 'LOGIN' | 'RESET' }) {
  return request.post<never, boolean>('/user/email/code', data)
}

export function loginByEmail(data: { email: string; emailCode: string }) {
  return request.post<never, LoginUserVO>('/user/login/email', data)
}

export function resetPassword(data: {
  email: string
  emailCode: string
  userPassword: string
  checkPassword: string
}) {
  return request.post<never, boolean>('/user/password/reset', data)
}

export function getGithubState() {
  return request.get<never, string>('/user/github/state')
}

/** GitHub OAuth：code 换登录态 */
export function githubLogin(code: string, state: string) {
  return request.get<never, LoginUserVO>('/user/github/login/callback', {
    params: { code, state },
  })
}

export function logout() {
  return request.post<never, boolean>('/user/logout')
}

export function getCurrentUser() {
  return request.get<never, LoginUserVO | null>('/user/current')
}

/** 修改昵称、头像和个人简介 */
export function updateUser(data: {
  id: number
  userName?: string
  userAvatar?: string
  userProfile?: string
}) {
  return request.post<never, boolean>('/user/update', data)
}

export function searchUsers(data: { userName?: string; current: number; pageSize: number }) {
  return request.post<never, PageResult<UserVO>>('/user/search', data)
}

/** 用户公开主页信息（脱敏） */
export function getUserById(userId: number) {
  return request.get<never, UserVO>('/user/get/vo', { params: { userId } })
}
