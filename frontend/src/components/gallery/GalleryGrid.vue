<script setup lang="ts">
// 图集/插画卡片网格（A2.3）：
// - album 专栏卡片：封面+标题，点击进入 /gallery 详情页（按上传顺序浏览）
// - illustration 单图：缩略图网格，点击打开原帖
// PLATE：方形图版 + 细线边框 + 等宽来源印
import { watch } from 'vue'
import { useRouter } from 'vue-router'
import FavoriteButton from '../favorite/FavoriteButton.vue'
import { useFavoriteStore } from '../../stores/favorite'
import type { GalleryCardItem } from '../../api/gallery'

const props = defineProps<{ items: GalleryCardItem[] }>()

const router = useRouter()
const favoriteStore = useFavoriteStore()

// 收藏状态批量回填：整格一次 IO（AI 结果块等无内嵌键的入口由这里兜底）
watch(
  () => props.items,
  (items) => {
    favoriteStore.ensureKnown(
      items.map((item) => ({
        type: item.kind === 'gallery' ? 'album' : 'illustration',
        key: item.sourceUrl || item.url,
      })),
    )
  },
  { immediate: true },
)

function openItem(item: GalleryCardItem) {
  if (item.kind === 'gallery' || item.galleryUrl) {
    router.push({ path: '/gallery', query: { url: item.galleryUrl || item.url } })
    return
  }
  // 单图类：优先打开原帖页（pixiv artwork 等），退化打开图片直链
  window.open(item.sourceUrl || item.url, '_blank')
}
</script>

<template>
  <div class="nx-gallery-grid">
    <div
      v-for="(item, i) in props.items"
      :key="item.sourceUrl || item.url + i"
      class="nx-gallery-card nx-fade-up"
      :style="{ animationDelay: `${i * 60}ms` }"
      @click="openItem(item)"
    >
      <div class="nx-gallery-cover">
        <img
          v-if="item.displayUrl || item.thumbUrl"
          :src="item.displayUrl || item.thumbUrl"
          :alt="item.title"
          loading="lazy"
          referrerpolicy="no-referrer"
        />
        <div v-else class="nx-gallery-cover--empty">暂无预览</div>
        <favorite-button
          :content-type="item.kind === 'gallery' ? 'album' : 'illustration'"
          :source="item.sourceName || 'gallery'"
          :content-key="item.sourceUrl || item.url"
          :title="item.title"
          :cover-url="item.displayUrl || item.thumbUrl"
          :detail-url="item.url"
          :tags="item.tags"
          class="nx-gallery-fav"
        />
      </div>
      <p class="nx-gallery-title" :title="item.title">{{ item.title }}</p>
      <div class="nx-gallery-meta">
        <span v-if="item.sourceName" class="nx-gallery-source nx-num">{{ item.sourceName }}</span>
        <span v-if="item.publishedAt" class="nx-gallery-date nx-num">{{ item.publishedAt.slice(0, 10) }}</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.nx-gallery-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(168px, 1fr));
  gap: 12px;
  margin-bottom: 12px;
}
.nx-gallery-card {
  background: var(--nx-surface);
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-card);
  overflow: hidden;
  cursor: pointer;
  transition: border-color 150ms ease, transform 200ms var(--nx-ease), box-shadow 200ms var(--nx-ease);
}
.nx-gallery-card:hover {
  border-color: var(--nx-rule-strong);
  transform: translateY(-2px);
  box-shadow: var(--nx-shadow-hover);
}
.nx-gallery-cover {
  position: relative;
  aspect-ratio: 3 / 4;
  background: var(--nx-paper-2);
  border-bottom: 1px solid var(--nx-rule);
}
.nx-gallery-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.nx-gallery-cover--empty {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--nx-ink-3);
  font-size: 12px;
}
.nx-gallery-fav {
  position: absolute;
  top: 6px;
  right: 6px;
  background: rgba(247, 244, 236, 0.9);
}
.nx-gallery-title {
  margin: 9px 10px 5px;
  font-size: 13px;
  font-weight: 500;
  color: var(--nx-ink);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.nx-gallery-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 10px 10px;
}
.nx-gallery-source {
  font-size: 10px;
  letter-spacing: 0.1em;
  text-transform: uppercase;
  color: var(--nx-src-picture);
  border: 1px solid currentColor;
  border-radius: var(--nx-radius-pill);
  padding: 1px 7px;
  line-height: 15px;
}
.nx-gallery-date {
  font-size: 11px;
  color: var(--nx-ink-3);
}
</style>
