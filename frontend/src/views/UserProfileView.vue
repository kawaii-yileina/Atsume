<script setup lang="ts">
// 用户主页：公开资料 + 该用户的帖子
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { UserOutlined } from '@ant-design/icons-vue'
import PostResultCard from '../components/search/PostResultCard.vue'
import ListState from '../components/search/ListState.vue'
import { getUserById, type UserVO } from '../api/user'
import { listPostsByUser, type PostVO } from '../api/post'

const route = useRoute()
const user = ref<UserVO | null>(null)
const posts = ref<PostVO[]>([])
const loading = ref(true)
const postsError = ref(false)

onMounted(async () => {
  const userId = Number(route.params.id)
  if (!Number.isFinite(userId) || userId <= 0) {
    loading.value = false
    return
  }
  // 公开资料（后端脱敏 VO）
  try {
    user.value = await getUserById(userId)
  } catch {
    user.value = null
  }
  // 该用户的公开帖子
  try {
    const result = await listPostsByUser(userId)
    posts.value = result.records
    postsError.value = false
  } catch {
    postsError.value = true
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="nx-profile-page">
    <section class="nx-profile-hero nx-fade-up">
      <a-avatar :size="64" :src="user?.userAvatar">
        <template #icon><user-outlined /></template>
      </a-avatar>
      <div>
        <h2 class="nx-profile-name">{{ user?.userName || '用户' }}</h2>
        <p class="nx-profile-bio">{{ user?.userProfile || '暂无简介' }}</p>
      </div>
    </section>

    <section class="nx-profile-posts">
      <h3>TA 的帖子</h3>
      <ListState :loading="loading" :error="postsError" :empty="posts.length === 0" />
      <div class="nx-profile-list">
        <post-result-card v-for="post in posts" :key="post.id" :post="post" />
      </div>
    </section>
  </div>
</template>

<style scoped>
.nx-profile-page {
  max-width: 800px;
  margin: 0 auto;
  padding: 24px 16px 48px;
}
.nx-profile-hero {
  display: flex;
  align-items: center;
  gap: 16px;
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  padding: 24px;
  margin-bottom: 24px;
}
.nx-profile-name {
  margin: 0;
}
.nx-profile-bio {
  margin: 4px 0 0;
  color: var(--nx-text-2);
}
.nx-profile-posts h3 {
  margin: 0 0 12px;
}
.nx-profile-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
</style>
