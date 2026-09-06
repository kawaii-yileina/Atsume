<script setup lang="ts">
// 图集浏览页（A2.3）：按上传顺序展示整组媒体，视频（iframe）在前、图片懒加载
// URL query.url 为唯一状态源，刷新/分享链接均可还原
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { ArrowLeftOutlined } from '@ant-design/icons-vue'
import { getGalleryDetail, type GalleryDetail } from '../api/gallery'

const route = useRoute()
const router = useRouter()

const galleryUrl = computed(() => String(route.query.url || ''))
const detail = ref<GalleryDetail | null>(null)
const loading = ref(false)
const error = ref(false)

async function load() {
  if (!galleryUrl.value) return
  loading.value = true
  error.value = false
  try {
    detail.value = await getGalleryDetail(galleryUrl.value)
  } catch {
    error.value = true
    message.warning('图集加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="nx-gallery-page">
    <div class="nx-gallery-head">
      <a-button size="small" @click="router.back()">
        <arrow-left-outlined /> 返回
      </a-button>
      <h1 class="nx-gallery-title">{{ detail?.title || '图集详情' }}</h1>
      <span v-if="detail" class="nx-gallery-count">{{ detail.total }} 项</span>
    </div>

    <div v-if="loading" class="nx-gallery-loading"><a-spin /></div>
    <a-empty v-else-if="error" description="图集加载失败" class="nx-gallery-empty" />

    <template v-else-if="detail">
      <a-spin :spinning="loading">
        <!-- 按上传顺序渲染：video（iframe 嵌入）在前，图片懒加载 -->
        <div class="nx-gallery-feed">
          <template v-for="(media, i) in detail.items" :key="media.url + i">
            <div v-if="media.type === 'video'" class="nx-media nx-media--video nx-fade-up">
              <iframe
                :src="media.url"
                allowfullscreen
                scrolling="no"
                frameborder="0"
                referrerpolicy="no-referrer"
              ></iframe>
            </div>
            <div v-else class="nx-media nx-fade-up">
              <img
                :src="media.url"
                :alt="`${detail.title} ${i + 1}`"
                loading="lazy"
                referrerpolicy="no-referrer"
              />
              <span class="nx-media-index">{{ i + 1 }} / {{ detail.total }}</span>
            </div>
          </template>
        </div>
      </a-spin>
    </template>
  </div>
</template>

<style scoped>
.nx-gallery-page {
  max-width: 760px;
  margin: 0 auto;
  padding: 24px 16px 48px;
}
.nx-gallery-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}
.nx-gallery-title {
  font-size: 16px;
  font-weight: 600;
  margin: 0;
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-gallery-count {
  color: var(--nx-text-3);
  font-size: 13px;
}
.nx-gallery-loading,
.nx-gallery-empty {
  padding: 80px 0;
  display: flex;
  justify-content: center;
}
.nx-gallery-feed {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.nx-media {
  position: relative;
  border-radius: var(--nx-radius-card);
  overflow: hidden;
  background: var(--nx-surface);
  box-shadow: var(--nx-shadow-hover);
}
.nx-media img {
  width: 100%;
  display: block;
}
.nx-media--video {
  aspect-ratio: 16 / 9;
}
.nx-media--video iframe {
  width: 100%;
  height: 100%;
  border: 0;
  display: block;
}
.nx-media-index {
  position: absolute;
  right: 8px;
  bottom: 8px;
  background: rgba(0, 0, 0, 0.45);
  color: #fff;
  font-size: 12px;
  border-radius: 10px;
  padding: 2px 8px;
}
</style>
