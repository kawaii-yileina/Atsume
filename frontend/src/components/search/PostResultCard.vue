<script setup lang="ts">
// 帖子结果卡片（PLATE）：来源色标 + 等宽印 + 宋体标题 + 标签注记
import { useRouter } from 'vue-router'
import type { PostVO } from '../../api/post'
import FavoriteButton from '../favorite/FavoriteButton.vue'
import { postPlainText } from '../../utils/postContent'

const props = defineProps<{ post: PostVO }>()
const router = useRouter()

function openDetail() {
  router.push(`/post/${props.post.id}`)
}
</script>

<template>
  <article class="nx-post-card nx-fade-up" @click="openDetail">
    <div class="nx-post-card-head">
      <span class="nx-source-tag nx-num">帖子</span>
      <h3 class="nx-post-title">{{ post.title }}</h3>
      <favorite-button
        class="nx-card-fav"
        content-type="post"
        source="nexus"
        :content-key="String(post.id)"
        :title="post.title"
        :detail-url="`/post/${post.id}`"
        :tags="post.tags"
      />
    </div>
    <p class="nx-post-content">{{ postPlainText(post.content) }}</p>
    <div class="nx-post-meta">
      <span v-for="tag in post.tags?.slice(0, 3)" :key="tag" class="nx-post-tag">#{{ tag }}</span>
      <span class="nx-meta-item nx-num">❤ {{ post.thumbCount }}</span>
      <span class="nx-meta-item nx-num">★ {{ post.favourCount }}</span>
      <span v-if="post.userName" class="nx-meta-item">@{{ post.userName }}</span>
    </div>
  </article>
</template>

<style scoped>
.nx-post-card {
  background: var(--nx-surface);
  border: 1px solid var(--nx-rule);
  border-left: 3px solid var(--nx-src-post);
  border-radius: var(--nx-radius-card);
  padding: 14px 16px;
  cursor: pointer;
  transition: border-color 150ms ease, background 150ms ease, transform 200ms var(--nx-ease),
    box-shadow 200ms var(--nx-ease);
}
.nx-post-card:hover {
  border-color: var(--nx-rule-strong);
  border-left-color: var(--nx-src-post);
  background: var(--nx-surface-hover);
  transform: translateY(-2px);
  box-shadow: var(--nx-shadow-hover);
}
.nx-post-card-head {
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
  color: var(--nx-src-post);
  border: 1px solid currentColor;
  border-radius: var(--nx-radius-pill);
  padding: 1px 8px;
  line-height: 16px;
}
.nx-post-title {
  margin: 0;
  font-family: var(--nx-font-display);
  font-size: 16px;
  font-weight: 600;
  color: var(--nx-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-post-content {
  margin: 7px 0;
  color: var(--nx-ink-2);
  font-size: 13px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.nx-post-meta {
  display: flex;
  align-items: center;
  gap: 14px;
  color: var(--nx-ink-3);
  font-size: 12px;
}
.nx-post-tag {
  color: var(--nx-seal);
}
</style>
