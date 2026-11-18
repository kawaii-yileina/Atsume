<script setup lang="ts">
// 发布/编辑帖子页（id 存在即编辑模式）
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { addPost, getPostById, updatePost } from '../api/post'
import RichTextEditor from '../components/editor/RichTextEditor.vue'
import { useAuthStore } from '../stores/auth'
import { sanitizePostHtml } from '../utils/postContent'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const loading = ref(false)

const form = reactive({
  id: undefined as number | undefined,
  title: '',
  content: '',
  tags: '',
})

// 编辑模式：预填帖子内容
const editId = Number(route.query.id)
if (Number.isFinite(editId) && editId > 0) {
  getPostById(editId).then((post) => {
    form.id = post.id
    form.title = post.title
    form.content = sanitizePostHtml(post.content)
    form.tags = post.tags?.join(', ') ?? ''
  })
}

function hasContent(html: string) {
  const container = document.createElement('div')
  container.innerHTML = html
  return Boolean(container.textContent?.trim() || container.querySelector('img, video, audio'))
}

async function onSubmit() {
  if (!auth.loginUser) {
    message.warning('请先登录')
    router.push('/login')
    return
  }
  if (!form.title.trim() || !hasContent(form.content)) {
    message.warning('标题和内容不能为空')
    return
  }
  loading.value = true
  try {
    const tags = form.tags.split(/[,，]/).map((tag) => tag.trim()).filter(Boolean).slice(0, 5)
    if (form.id) {
      await updatePost({ id: form.id, title: form.title, content: form.content, tags })
    } else {
      const postId = await addPost({ title: form.title, content: form.content, tags })
      message.success('发布成功')
      router.push(`/post/${postId}`)
      return
    }
    message.success('更新成功')
    router.push(`/post/${form.id}`)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="nx-write-page">
    <div class="nx-write-card nx-fade-up">
      <h2 class="nx-write-title">{{ form.id ? '编辑帖子' : '发布帖子' }}</h2>
      <a-form layout="vertical">
        <a-form-item label="标题">
          <a-input
            v-model:value="form.title"
            placeholder="一句话说清主题（最长 80 字）"
            :maxlength="80"
            show-count
          />
        </a-form-item>
        <a-form-item label="正文">
          <RichTextEditor v-model="form.content" />
        </a-form-item>
        <a-form-item label="标签（逗号分隔，最多 5 个）">
          <a-input v-model:value="form.tags" placeholder="如：Spring Boot, Elasticsearch" />
        </a-form-item>
        <a-button type="primary" :loading="loading" @click="onSubmit">
          {{ form.id ? '保存修改' : '发布' }}
        </a-button>
      </a-form>
    </div>
  </div>
</template>

<style scoped>
.nx-write-page {
  max-width: 800px;
  margin: 0 auto;
  padding: 24px 16px 48px;
}
.nx-write-card {
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  padding: 32px;
}
.nx-write-title {
  margin: 0 0 24px;
}
</style>
