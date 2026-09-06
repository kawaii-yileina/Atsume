<script setup lang="ts">
// 帖子结果卡片：来源色描边 + 标签 + 互动数据
import { useRouter } from 'vue-router'
import type { PostVO } from '../../api/post'
import FavoriteButton from '../favorite/FavoriteButton.vue'

const props = defineProps<{ post: PostVO }>()
const router = useRouter()

function openDetail() {
  router.push(`/post/${props.post.id}`)
}
</script>

<template>
  <article class="nx-post-card nx-fade-up" @click="openDetail">
    <div class="nx-post-card-head">
      <span class="nx-source-tag">帖子</span>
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
    <p class="nx-post-content">{{ post.content }}</p>
    <div class="nx-post-meta">
      <span v-for="tag in post.tags?.slice(0, 3)" :key="tag" class="nx-post-tag">#{{ tag }}</span>
      <span class="nx-meta-item">❤ {{ post.thumbCount }}</span>
      <span class="nx-meta-item">⭐ {{ post.favourCount }}</span>
      <span v-if="post.userName" class="nx-meta-item">@{{ post.userName }}</span>
    </div>
  </article>
</template>

<style scoped>
.nx-post-card {
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  border-left: 3px solid var(--nx-src-post);
  padding: 12px 16px;
  cursor: pointer;
  transition: box-shadow 150ms ease;
}
.nx-post-card:hover {
  box-shadow: var(--nx-shadow-hover);
}
.nx-post-card-head {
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
  color: var(--nx-src-post);
  background: rgba(79, 107, 255, 0.1);
}
.nx-post-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--nx-text-1);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-post-content {
  margin: 6px 0;
  color: var(--nx-text-2);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.nx-post-meta {
  display: flex;
  align-items: center;
  gap: 12px;
  color: var(--nx-text-3);
  font-size: 12px;
}
.nx-post-tag {
  color: var(--nx-primary);
}
</style>
