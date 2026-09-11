<script setup lang="ts">
// 网页结果卡片（PLATE）：左侧来源色标 + 等宽来源印 + 宋体标题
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
      <span class="nx-source-tag nx-num">{{ SOURCE_LABELS[result.source] || result.source }}</span>
      <p class="nx-web-title">{{ result.title }}</p>
      <favorite-button
        class="nx-card-fav"
        content-type="web"
        :source="result.source"
        :content-key="result.url"
        :title="result.title"
        :detail-url="result.url"
      />
    </div>
    <p v-if="result.snippet" class="nx-web-snippet">{{ result.snippet }}</p>
  </a>
</template>

<style scoped>
.nx-web-card {
  display: block;
  background: var(--nx-surface);
  border: 1px solid var(--nx-rule);
  border-left: 3px solid var(--nx-src-web);
  border-radius: var(--nx-radius-card);
  padding: 14px 16px;
  text-decoration: none;
  transition: border-color 150ms ease, background 150ms ease, transform 200ms var(--nx-ease),
    box-shadow 200ms var(--nx-ease);
}
.nx-web-card:hover {
  border-color: var(--nx-rule-strong);
  border-left-color: var(--nx-src-web);
  background: var(--nx-surface-hover);
  transform: translateY(-2px);
  box-shadow: var(--nx-shadow-hover);
}
.nx-web-card-head {
  display: flex;
  align-items: center;
  gap: 10px;
}
.nx-card-fav {
  margin-left: auto;
}
.nx-source-tag {
  flex-shrink: 0;
  font-size: 10px;
  letter-spacing: 0.12em;
  text-transform: uppercase;
  color: var(--nx-src-web);
  border: 1px solid currentColor;
  border-radius: var(--nx-radius-pill);
  padding: 1px 8px;
  line-height: 16px;
}
.nx-web-title {
  margin: 0;
  font-family: var(--nx-font-display);
  font-size: 16px;
  font-weight: 600;
  color: var(--nx-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-web-snippet {
  margin: 7px 0 0;
  color: var(--nx-ink-2);
  font-size: 13px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
</style>
