import request from './request'

/** 图集卡片（album=专栏模式：封面+标题；illustration=单图） */
export interface GalleryCardItem {
  kind?: string
  title: string
  /** 专栏页/单图直链 */
  url: string
  thumbUrl?: string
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
}

export interface GalleryDetail {
  title: string
  cover?: string
  total: number
  items: GalleryMediaItem[]
}

/** 图集详情（按上传顺序的媒体列表，视频在前） */
export function getGalleryDetail(url: string) {
  return request.get<never, GalleryDetail>('/gallery/detail', { params: { url } })
}
