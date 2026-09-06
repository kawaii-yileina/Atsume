<script setup lang="ts">
// 管理后台 · 帖子管理：顶部筛选 + 表格 + 分页 + 删除
import { onMounted, reactive, ref } from 'vue'
import { message, Modal } from 'ant-design-vue'
import { useRouter } from 'vue-router'
import { deletePost, listPostsAdmin, type PostVO } from '../../api/post'
import { useAuthStore } from '../../stores/auth'

const router = useRouter()
const auth = useAuthStore()

const records = ref<PostVO[]>([])
const total = ref(0)
const loading = ref(false)
const query = reactive({ current: 1, pageSize: 10, title: '' })

async function load() {
  if (!auth.isAdmin()) {
    message.warning('仅管理员可访问')
    router.push('/')
    return
  }
  loading.value = true
  try {
    const result = await listPostsAdmin({
      current: query.current,
      pageSize: query.pageSize,
      title: query.title || undefined,
    })
    records.value = result.records
    total.value = Number(result.total)
  } finally {
    loading.value = false
  }
}

function onDelete(record: PostVO) {
  Modal.confirm({
    title: '删除帖子',
    content: `确定删除「${record.title}」吗？`,
    async onOk() {
      await deletePost(record.id)
      message.success('已删除')
      load()
    },
  })
}

onMounted(load)
</script>

<template>
  <div class="nx-admin-page">
    <h2>帖子管理</h2>
    <div class="nx-admin-filter">
      <a-input-search
        v-model:value="query.title"
        placeholder="按标题搜索"
        style="max-width: 320px"
        @search="() => { query.current = 1; load() }"
      />
    </div>
    <a-table
      :columns="[
        { title: 'ID', dataIndex: 'id', width: 80 },
        { title: '标题', dataIndex: 'title', ellipsis: true },
        { title: '作者', dataIndex: 'userName', width: 120 },
        { title: '点赞', dataIndex: 'thumbCount', width: 80 },
        { title: '收藏', dataIndex: 'favourCount', width: 80 },
        { title: '发布时间', dataIndex: 'createTime', width: 180 },
        { title: '操作', key: 'action', width: 100 },
      ]"
      :data-source="records"
      :loading="loading"
      :pagination="{
        current: query.current,
        pageSize: query.pageSize,
        total,
        onChange: (page: number) => { query.current = page; load() },
      }"
      row-key="id"
    >
      <template #bodyCell="{ column, record }">
        <template v-if="column.key === 'action'">
          <a-button type="link" size="small" @click="router.push(`/post/write?id=${record.id}`)">
            编辑
          </a-button>
          <a-button type="link" danger size="small" @click="onDelete(record)">删除</a-button>
        </template>
      </template>
    </a-table>
  </div>
</template>

<style scoped>
.nx-admin-page {
  max-width: 1200px;
  margin: 0 auto;
  padding: 24px 16px 48px;
}
.nx-admin-filter {
  margin-bottom: 16px;
}
</style>
