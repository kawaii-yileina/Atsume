<script setup lang="ts">
// 网页结果卡片：左侧来源色描边 + 来源引擎 Tag（PRD §9.5）
import type { WebResult } from '../../api/search'
import FavoriteButton from '../favorite/FavoriteButton.vue'

defineProps<{ result: WebResult }>()

const SOURCE_LABELS: Record<string, string> = {
  bing: '必应',
  baidu: '百度',
  sogou: '搜狗',
  api: '官方API',
}
</script>

<template>
  <a :href="result.url" target="_blank" rel="noopener noreferrer" class="nx-web-card">
    <div class="nx-web-card-head">
      <span class="nx-source-tag">{{ SOURCE_LABELS[result.source] || result.source }}</span>
      <p class="nx-web-title">{{ result.title }}</p>
      <favorite-button
        class="nx-card-fav"
        content-type="web"
        :source="result.source"
        :content-key="result.url"
        :title="result.title"
        :detail-url="result.url"
        :tags="[result.source]"
      />
    </div>
    <p v-if="result.snippet" class="nx-web-snippet">{{ result.snippet }}</p>
  </a>
</template>

<style scoped>
.nx-web-card {
  display: block;
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  border-left: 3px solid var(--nx-src-web);
  padding: 12px 16px;
  text-decoration: none;
  transition: box-shadow 150ms ease;
}
.nx-web-card:hover {
  box-shadow: var(--nx-shadow-hover);
}
.nx-web-card-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.nx-card-fav {
  margin-left: auto;
}
.nx-source-tag {
  flex-shrink: 0;
  height: 22px;
  line-height: 22px;
  padding: 0 10px;
  border-radius: var(--nx-radius-pill);
  font-size: 12px;
  color: var(--nx-src-web);
  background: rgba(0, 183, 130, 0.1);
}
.nx-web-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--nx-text-1);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-web-snippet {
  margin: 6px 0 0;
  color: var(--nx-text-2);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
</style>
