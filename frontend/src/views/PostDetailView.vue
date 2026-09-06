<script setup lang="ts">
// 帖子详情页：Markdown 渲染（DOMPurify 消毒后才允许 v-html，编码要求 §6.2）
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { message } from 'ant-design-vue'
import DOMPurify from 'dompurify'
import { marked } from 'marked'
import { favourPost, getPostById, thumbPost, type PostVO } from '../api/post'
import { useAuthStore } from '../stores/auth'

const route = useRoute()
const auth = useAuthStore()

const post = ref<PostVO | null>(null)
const loading = ref(true)
const thumbLoading = ref(false)
const favourLoading = ref(false)

/** 消毒后的 Markdown HTML（唯一允许 v-html 的位置） */
const safeHtml = computed(() => {
  if (!post.value?.content) return ''
  return DOMPurify.sanitize(marked.parse(post.value.content) as string)
})

onMounted(async () => {
  const postId = Number(route.params.id)
  if (!Number.isFinite(postId) || postId <= 0) {
    message.error('帖子不存在')
    loading.value = false
    return
  }
  try {
    post.value = await getPostById(postId)
  } finally {
    loading.value = false
  }
})

/** 点赞（未登录引导去登录页） */
async function onThumb() {
  if (!requireLogin()) return
  if (!post.value || thumbLoading.value) return
  thumbLoading.value = true
  try {
    const thumb = await thumbPost(post.value.id)
    post.value.thumbCount += thumb ? 1 : -1
  } finally {
    thumbLoading.value = false
  }
}

/** 收藏 */
async function onFavour() {
  if (!requireLogin()) return
  if (!post.value || favourLoading.value) return
  favourLoading.value = true
  try {
    const favour = await favourPost(post.value.id)
    post.value.favourCount += favour ? 1 : -1
    message.success(favour ? '已收藏' : '已取消收藏')
  } finally {
    favourLoading.value = false
  }
}

function requireLogin() {
  if (!auth.loginUser) {
    message.warning('请先登录')
    return false
  }
  return true
}
</script>

<template>
  <div class="nx-post-detail">
    <a-breadcrumb class="nx-breadcrumb">
      <a-breadcrumb-item><router-link to="/">首页</router-link></a-breadcrumb-item>
      <a-breadcrumb-item>帖子详情</a-breadcrumb-item>
    </a-breadcrumb>

    <a-spin v-if="loading" class="nx-detail-spin" />
    <template v-else-if="post">
      <article class="nx-detail-card nx-fade-up">
        <h1 class="nx-detail-title">{{ post.title }}</h1>
        <div class="nx-detail-author">
          <router-link :to="`/user/${post.userId}`" class="nx-author-link">
            <a-avatar :size="32" :src="post.userAvatar">{{ post.userName?.[0] || 'N' }}</a-avatar>
            <span>{{ post.userName || `用户${post.userId}` }}</span>
          </router-link>
          <span class="nx-detail-time">{{ post.createTime }}</span>
          <span v-for="tag in post.tags" :key="tag" class="nx-detail-tag">#{{ tag }}</span>
        </div>
        <!-- v-html 唯一合法位置：内容已经 DOMPurify 消毒 -->
        <div class="nx-detail-content" v-html="safeHtml" />

        <div class="nx-detail-actions">
          <a-button :loading="thumbLoading" @click="onThumb">
            ❤ {{ post.thumbCount }}
          </a-button>
          <a-button :loading="favourLoading" @click="onFavour">
            ⭐ 收藏（{{ post.favourCount }}）
          </a-button>
        </div>
      </article>
    </template>
    <a-empty v-else description="帖子不存在或已被删除" />
  </div>
</template>

<style scoped>
.nx-post-detail {
  max-width: 720px;
  margin: 0 auto;
  padding: 24px 16px 48px;
}
.nx-breadcrumb {
  margin-bottom: 16px;
}
.nx-detail-spin {
  display: block;
  margin: 64px auto;
}
.nx-detail-card {
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  padding: 32px;
}
.nx-detail-title {
  margin: 0 0 16px;
  font-size: 24px;
  line-height: 1.4;
}
.nx-detail-author {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-bottom: 16px;
  border-bottom: 1px solid rgba(28, 32, 68, 0.06);
}
.nx-author-link {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--nx-text-1);
  text-decoration: none;
}
.nx-detail-time {
  color: var(--nx-text-3);
  font-size: 12px;
}
.nx-detail-tag {
  color: var(--nx-primary);
  font-size: 12px;
}
.nx-detail-content {
  padding: 20px 0;
  word-break: break-word;
}
.nx-detail-actions {
  display: flex;
  gap: 12px;
  padding-top: 16px;
  border-top: 1px solid rgba(28, 32, 68, 0.06);
}
</style>
