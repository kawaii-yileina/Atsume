<script setup lang="ts">
// 发掘卡片（A3.3）：封面 + 标题 + 来源，喜欢/不喜欢反馈（props in / events out）
import { LikeOutlined, DislikeOutlined } from '@ant-design/icons-vue'
import type { DiscoveryItem } from '../../api/discovery'

defineProps<{ item: DiscoveryItem }>()

const emit = defineEmits<{
  (e: 'feedback', id: number, action: 'like' | 'dislike'): void
  (e: 'open', item: DiscoveryItem): void
}>()

function onOpen(item: DiscoveryItem) {
  // album 专栏走图集浏览页，其余开原帖
  if (item.searchType === 'album' && item.detailUrl) {
    emit('open', item)
    return
  }
  if (item.detailUrl) {
    window.open(item.detailUrl, '_blank')
  }
}
</script>

<template>
  <div class="nx-discovery-card nx-fade-up">
    <div class="nx-discovery-cover" @click="onOpen(item)">
      <img
        v-if="item.coverUrl"
        :src="item.coverUrl"
        :alt="item.title"
        loading="lazy"
        referrerpolicy="no-referrer"
      />
      <div v-else class="nx-discovery-cover--empty">暂无预览</div>
    </div>
    <p class="nx-discovery-title" :title="item.title">{{ item.title }}</p>
    <div class="nx-discovery-meta">
      <a-tag v-if="item.source" color="purple">{{ item.source }}</a-tag>
      <div class="nx-discovery-actions">
        <a-button size="small" type="text" @click="emit('feedback', item.id, 'like')">
          <like-outlined style="color: var(--nx-success)" />
        </a-button>
        <a-button size="small" type="text" @click="emit('feedback', item.id, 'dislike')">
          <dislike-outlined style="color: var(--nx-text-3)" />
        </a-button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.nx-discovery-card {
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  box-shadow: var(--nx-shadow-hover);
  overflow: hidden;
  transition: transform 120ms ease;
}
.nx-discovery-card:hover {
  transform: translateY(-2px);
}
.nx-discovery-cover {
  aspect-ratio: 3 / 4;
  background: rgba(120, 120, 140, 0.12);
  cursor: pointer;
  position: relative;
}
.nx-discovery-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.nx-discovery-cover--empty {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--nx-text-3);
  font-size: 12px;
}
.nx-discovery-title {
  margin: 8px 10px 4px;
  font-size: 13px;
  font-weight: 500;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.nx-discovery-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 8px 8px 10px;
}
.nx-discovery-actions {
  display: flex;
  gap: 2px;
}
</style>
