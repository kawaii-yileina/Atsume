import { ref } from 'vue'
import { defineStore } from 'pinia'
import { existsBatch } from '../api/agent'

/**
 * 收藏状态 store：全站卡片的收藏回显唯一数据源
 * <p>设计目标：消灭逐卡片 N+1 网络请求——</p>
 * <ul>
 *   <li>搜索类接口已在响应体内嵌 favoritedKeys，页面加载后一次性写入本 store；</li>
 *   <li>无内嵌字段的网格（图片/AI 结果块）通过 ensureKnown 合并成一次批量 IO；</li>
 *   <li>FavoriteButton 只读本 store，不再各自发请求。</li>
 * </ul>
 */
export const useFavoriteStore = defineStore('favorite', () => {
  /** 复合键 "类型:键" → 是否已收藏（仅存已知状态，未知=键不存在） */
  const map = ref<Record<string, boolean>>({})

  /** 与后端 FavoriteKeyUtils / 卡片 content-key 对齐的键提取 */
  function keyOf(type: string, item: Record<string, unknown> | null | undefined): string | null {
    if (!item) return null
    switch (type) {
      case 'picture':
      case 'web':
        return typeof item.url === 'string' ? item.url : null
      case 'post':
      case 'user':
        return item.id === undefined || item.id === null ? null : String(item.id)
      case 'album':
      case 'illustration':
        return (typeof item.sourceUrl === 'string' && item.sourceUrl) ||
          (typeof item.url === 'string' ? item.url : '') || null
      case 'novel':
      case 'comic':
      case 'anime':
      case 'drama':
        return (typeof item.sourceUrl === 'string' && item.sourceUrl) ||
          (typeof item.detailUrl === 'string' ? item.detailUrl : '') || null
      default:
        return null
    }
  }

  function composite(type: string, key: string) {
    return `${type}:${key}`
  }

  /** 标记单个内容收藏状态（toggle 成功后调用） */
  function mark(type: string, key: string, value: boolean) {
    if (key) map.value[composite(type, key)] = value
  }

  /** 批量写入后端回传的已收藏复合键 */
  function markManyKnown(keys: string[]) {
    keys.forEach((k) => {
      if (k) map.value[k] = true
    })
  }

  /**
   * 确保一批 (类型, 键) 的状态已知：过滤未知项合并为一次批量 IO，
   * 先占位 false 防重复请求，再用批量结果纠正为 true
   */
  async function ensureKnown(entries: { type: string; key: string }[]) {
    const unknown = entries.filter(
      (e) => e.key && map.value[composite(e.type, e.key)] === undefined,
    )
    if (!unknown.length) return
    unknown.forEach((e) => {
      map.value[composite(e.type, e.key)] = false
    })
    try {
      const existing = await existsBatch(
        unknown.map((e) => ({ contentType: e.type, contentKey: e.key })),
      )
      markManyKnown(existing ?? [])
    } catch {
      // 批量查询失败保持占位 false：可用性优先，下次进入页面会重试
    }
  }

  /**
   * 从结果块批量回填收藏状态（AI 对话结果块专用）：
   * 仅在结果块产生/加载时调用一次，替代对消息数组的 deep watch，避免每 token 全量遍历
   */
  function ensureKnownForBlocks(blocks: { type: string; items: unknown[] }[]) {
    const entries: { type: string; key: string }[] = []
    for (const block of blocks) {
      if (block.type !== 'web' && block.type !== 'post' && block.type !== 'user') continue
      for (const item of block.items as Record<string, unknown>[]) {
        const key = keyOf(block.type, item)
        if (key) entries.push({ type: block.type, key })
      }
    }
    return ensureKnown(entries)
  }

  /** 按钮读取：仅当状态已知时返回，避免误显示 */
  function is(type: string, key: string): boolean {
    return map.value[composite(type, key)] === true
  }

  function isKnown(type: string, key: string): boolean {
    return key ? map.value[composite(type, key)] !== undefined : true
  }

  return { map, keyOf, mark, markManyKnown, ensureKnown, ensureKnownForBlocks, is, isKnown }
})
