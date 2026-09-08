import request from './request'

/** 画像条目（标签或关键词 + 权重） */
export interface TasteEntry {
  tag?: string
  keyword?: string
  weight: number
}

/** 我的画像（标签 + 关键词，按权重降序） */
export interface TasteProfile {
  tags: TasteEntry[]
  keywords: TasteEntry[]
}

/** 我的画像（隐私红线：可查看） */
export function getMyTasteProfile() {
  return request.get<never, TasteProfile>('/taste/me')
}

/** 一键清除画像（隐私红线） */
export function clearMyTasteProfile() {
  return request.delete<never, boolean>('/taste/me')
}
