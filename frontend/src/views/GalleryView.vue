<script setup lang="ts">
// 图集浏览页（A2.3）：按上传顺序展示整组媒体，视频（iframe）在前、图片懒加载
// URL query.url 为唯一状态源，刷新/分享链接均可还原
// 源站统计（pixiv 收藏/浏览）与"前往原站"跳转（带安全提醒）
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { message, Modal } from 'ant-design-vue'
import {
  ArrowLeftOutlined,
  BookOutlined,
  EyeOutlined,
  ExportOutlined,
} from '@ant-design/icons-vue'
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

/** 跳转源站前的安全提醒：确认后新标签页打开（noopener 防止反向标签劫持） */
function openSourceSite() {
  const target = detail.value?.sourceUrl || galleryUrl.value
  if (!target) return
  let host = ''
  try {
    host = new URL(target).hostname
  } catch {
    return
  }
  Modal.confirm({
    title: '即将前往外部网站',
    content: `你将离开本站，访问第三方网站：${host}。外部内容与账号安全与本站无关，请注意核对网址，谨防钓鱼。`,
    okText: '继续访问',
    cancelText: '取消',
    onOk: () => {
      window.open(target, '_blank', 'noopener,noreferrer')
    },
  })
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
      <span v-if="detail?.bookmarkCount != null" class="nx-gallery-stat">
        <book-outlined /> {{ detail.bookmarkCount }}
      </span>
      <span v-if="detail?.viewCount != null" class="nx-gallery-stat">
        <eye-outlined /> {{ detail.viewCount }}
      </span>
      <span v-if="detail" class="nx-gallery-count">{{ detail.total }} 项</span>
      <a-button
        v-if="detail?.sourceUrl || galleryUrl"
        size="small"
        class="nx-gallery-source"
        @click="openSourceSite"
      >
        <export-outlined /> 前往原站
      </a-button>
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
                :src="media.displayUrl || media.url"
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
.nx-gallery-stat {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--nx-text-3);
  font-size: 13px;
  white-space: nowrap;
}
.nx-gallery-source {
  white-space: nowrap;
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
