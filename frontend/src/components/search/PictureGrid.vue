<script setup lang="ts">
// 图片网格：CSS Grid 等比裁剪 + 懒加载 + 失败占位 + 单图收藏
import { ref, watch } from 'vue'
import type { Picture } from '../../api/search'
import FavoriteButton from '../favorite/FavoriteButton.vue'
import { useFavoriteStore } from '../../stores/favorite'

const props = defineProps<{ pictures: Picture[] }>()

const favoriteStore = useFavoriteStore()

// 收藏状态批量回填：整格一次 IO（响应体无内嵌键的入口由这里兜底）
watch(
  () => props.pictures,
  (pictures) => {
    favoriteStore.ensureKnown(
      pictures.map((pic) => ({ type: 'picture', key: favoriteStore.keyOf('picture', pic as unknown as Record<string, unknown>) ?? '' })),
    )
  },
  { immediate: true },
)

/** 记录加载失败的图片 url，展示占位 */
const failedUrls = ref(new Set<string>())

function onImgError(url: string) {
  failedUrls.value.add(url)
}
</script>

<template>
  <div class="nx-picture-grid">
    <a
      v-for="pic in pictures"
      :key="pic.url"
      :href="pic.url"
      target="_blank"
      rel="noopener noreferrer"
      class="nx-picture-item"
      :title="pic.title"
    >
      <img
        v-if="!failedUrls.has(pic.url)"
        :src="pic.url"
        :alt="pic.title"
        loading="lazy"
        referrerpolicy="no-referrer"
        @error="onImgError(pic.url)"
      />
      <div v-else class="nx-picture-placeholder">图片加载失败</div>
      <favorite-button
        class="nx-picture-fav"
        content-type="picture"
        source="bing"
        :content-key="pic.url"
        :title="pic.title || '图片'"
        :cover-url="pic.url"
        :detail-url="pic.url"
      />
      <span v-if="pic.title" class="nx-picture-title">{{ pic.title }}</span>
    </a>
  </div>
</template>

<style scoped>
.nx-picture-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 12px;
}
@media (max-width: 768px) {
  .nx-picture-grid {
    grid-template-columns: repeat(2, 1fr);
  }
}
.nx-picture-item {
  position: relative;
  aspect-ratio: 4 / 3;
  border-radius: 8px;
  overflow: hidden;
  background: rgba(28, 32, 68, 0.04);
  display: block;
}
.nx-picture-item img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 200ms ease;
}
.nx-picture-item:hover img {
  transform: scale(1.03);
}
.nx-picture-placeholder {
  width: 100%;
  height: 100%;
  display: grid;
  place-items: center;
  color: var(--nx-text-3);
  font-size: 12px;
}
.nx-picture-fav {
  position: absolute;
  top: 6px;
  right: 6px;
  z-index: 2;
  background: rgba(255, 255, 255, 0.85);
  border-radius: 50%;
  padding: 4px;
  opacity: 0;
  transition: opacity 150ms ease;
}
.nx-picture-item:hover .nx-picture-fav {
  opacity: 1;
}
.nx-picture-title {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 4px 8px;
  font-size: 12px;
  color: var(--nx-text-inverse);
  background: rgba(14, 18, 48, 0.6);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  opacity: 0;
  transition: opacity 150ms ease;
}
.nx-picture-item:hover .nx-picture-title {
  opacity: 1;
}
</style>
