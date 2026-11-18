<script setup lang="ts">
import { watch } from 'vue'
import type { WorkItem } from '../../api/work'
import FavoriteButton from '../favorite/FavoriteButton.vue'
import { useFavoriteStore } from '../../stores/favorite'

const props = defineProps<{
  items: WorkItem[]
}>()

const favoriteStore = useFavoriteStore()

watch(
  () => props.items,
  (items) => {
    favoriteStore.ensureKnown(
      items.map((item) => ({
        type: item.contentType,
        key: item.sourceUrl || item.detailUrl,
      })),
    )
  },
  { immediate: true },
)

const typeLabels: Record<string, string> = {
  novel: '小说',
  comic: '漫画',
  anime: '番剧',
  drama: '连续剧',
}

const statusLabels: Record<string, string> = {
  ONGOING: '连载中',
  COMPLETED: '已完结',
  UNKNOWN: '状态未知',
}

function labelOf(type?: string): string {
  return typeLabels[type ?? ''] ?? '作品'
}

function statusOf(status?: string): string {
  return status && statusLabels[status] ? statusLabels[status] : ''
}

function unitText(item: WorkItem): string {
  if (item.latestUnit) return item.latestUnit
  if (item.totalUnits) return `共 ${item.totalUnits} 章/集`
  return ''
}
</script>

<template>
  <div class="nx-work-grid">
    <router-link
      v-for="item in props.items"
      :key="`${item.contentType}|${item.title}|${item.detailUrl}`"
      :to="{
        path: '/work',
        query: {
          url: item.detailUrl,
          title: item.title,
          type: item.contentType,
        },
      }"
      class="nx-work-card nx-fade-up"
    >
      <div class="nx-work-cover">
        <img v-if="item.coverUrl" :src="item.coverUrl" :alt="item.title" loading="lazy" />
        <span v-else class="nx-work-cover-fallback">{{ labelOf(item.contentType) }}</span>
        <span class="nx-work-type">{{ labelOf(item.contentType) }}</span>
        <favorite-button
          class="nx-work-fav"
          :content-type="item.contentType"
          :source="item.sourceName || 'work'"
          :content-key="item.sourceUrl || item.detailUrl"
          :title="item.title"
          :cover-url="item.coverUrl"
          :detail-url="item.detailUrl"
          :tags="item.tags"
        />
      </div>
      <div class="nx-work-body">
        <h3 class="nx-work-title">{{ item.title }}</h3>
        <p v-if="item.author || item.artist" class="nx-work-meta">
          {{ item.author || item.artist }}
        </p>
        <p v-if="statusOf(item.status) || unitText(item)" class="nx-work-meta">
          <span v-if="statusOf(item.status)" class="nx-work-status">{{ statusOf(item.status) }}</span>
          <span v-if="unitText(item)">{{ unitText(item) }}</span>
        </p>
        <p v-if="item.description" class="nx-work-desc">{{ item.description }}</p>
        <div v-if="item.tags?.length" class="nx-work-tags">
          <span v-for="tag in item.tags.slice(0, 4)" :key="tag">{{ tag }}</span>
        </div>
        <p class="nx-work-source">
          {{ item.sourceName }}
          <span v-if="(item.sources?.length ?? 0) > 1">· {{ item.sources?.length }} 个播放源</span>
        </p>
      </div>
    </router-link>
  </div>
</template>

<style scoped>
.nx-work-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 18px;
}
.nx-work-card {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-card);
  background: var(--nx-paper);
  color: inherit;
  text-decoration: none;
  transition: transform 0.2s ease, border-color 0.2s ease;
}
.nx-work-card:hover {
  transform: translateY(-2px);
  border-color: var(--nx-accent);
}
.nx-work-cover {
  position: relative;
  aspect-ratio: 3 / 4;
  overflow: hidden;
  background: linear-gradient(135deg, var(--nx-rule), var(--nx-paper-2));
}
.nx-work-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.nx-work-cover-fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 100%;
  color: var(--nx-ink-2);
  font-family: var(--nx-font-display);
  font-size: 22px;
}
.nx-work-fav {
  position: absolute;
  top: 6px;
  right: 6px;
  border-radius: 999px;
  background: rgba(0, 0, 0, 0.5);
  color: #fff;
}
.nx-work-type {
  position: absolute;
  top: 10px;
  left: 10px;
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(0, 0, 0, 0.65);
  color: #fff;
  font-size: 11px;
}
.nx-work-body {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px 14px 14px;
}
.nx-work-title {
  margin: 0;
  font-size: 15px;
  line-height: 1.4;
}
.nx-work-meta,
.nx-work-source {
  margin: 0;
  color: var(--nx-ink-2);
  font-size: 12px;
}
.nx-work-status {
  margin-right: 8px;
  color: var(--nx-accent);
}
.nx-work-desc {
  display: -webkit-box;
  margin: 0;
  overflow: hidden;
  color: var(--nx-ink-2);
  font-size: 12px;
  line-height: 1.55;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}
.nx-work-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.nx-work-tags span {
  padding: 1px 6px;
  border: 1px solid var(--nx-rule);
  border-radius: 999px;
  color: var(--nx-ink-2);
  font-size: 11px;
}
</style>
