import request from './request'

/** 图集卡片（album=专栏模式：封面+标题；illustration=单图） */
export interface GalleryCardItem {
  kind?: string
  title: string
  /** 专栏页/单图直链 */
  url: string
  thumbUrl?: string
  /** 服务端代理后的展示地址（pixiv 等需要 Referer/Cookie 的图片） */
  displayUrl?: string
  /** 原帖地址（pixiv artwork 页等） */
  sourceUrl?: string
  galleryUrl?: string
  tags?: string[]
  author?: string
  publishedAt?: string
  sourceName?: string
}

/** 图集详情媒体项 */
export interface GalleryMediaItem {
  type: 'image' | 'video'
  url: string
  /** 服务端代理后的展示地址，视频为空 */
  displayUrl?: string
}

export interface GalleryDetail {
  title: string
  cover?: string
  total: number
  /** 收藏数（pixiv 等源站提供时返回） */
  bookmarkCount?: number
  /** 浏览数（pixiv 等源站提供时返回） */
  viewCount?: number
  /** 原帖地址（前往源站按钮用） */
  sourceUrl?: string
  items: GalleryMediaItem[]
}

/** 图集详情（按上传顺序的媒体列表，视频在前） */
export function getGalleryDetail(url: string) {
  return request.get<never, GalleryDetail>('/gallery/detail', { params: { url } })
}
