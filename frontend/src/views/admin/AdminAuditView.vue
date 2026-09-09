<script setup lang="ts">
// 审核台（A3.4，admin）：发掘池管理（下架/恢复）+ 脚本源健康记录（失败计数/热重载）
import { onMounted, ref } from 'vue'
import { message } from 'ant-design-vue'
import { ReloadOutlined } from '@ant-design/icons-vue'
import request from '../../api/request'
import type { PageResult } from '../../api/agent'

// ---- 发掘池管理 ----
interface AdminDiscoveryItem {
  id: number
  userId: number
  searchType: string
  title?: string
  contentKey: string
  source?: string
  status: string
  sourceKeyword?: string
  createTime?: string
}

const items = ref<AdminDiscoveryItem[]>([])
const total = ref(0)
const current = ref(1)
const statusFilter = ref('')
const loading = ref(false)

const STATUS_LABELS: Record<string, string> = {
  pending: '待反馈',
  liked: '已喜欢',
  disliked: '已不喜欢',
  removed: '已下架',
}

async function load() {
  loading.value = true
  try {
    const result = await request.get<never, PageResult & { records: AdminDiscoveryItem[] }>(
      '/discovery/admin/list',
      { params: { current: current.value, pageSize: 10, status: statusFilter.value || undefined } },
    )
    items.value = result.records
    total.value = Number(result.total)
  } finally {
    loading.value = false
  }
}

async function onModerate(item: AdminDiscoveryItem, remove: boolean) {
  await request.post(`/discovery/admin/${item.id}/moderate`, null, { params: { remove } })
  message.success(remove ? '已下架' : '已恢复')
  await load()
}

// ---- 脚本源健康记录 ----
interface ScriptHealthRow {
  name: string
  searchType: string
  displayName: string
  requiresAuth: boolean
  location: string
  failureCount: number
}

const scriptHealth = ref<{ lastReloadTime?: string; scripts: ScriptHealthRow[] } | null>(null)
const reloading = ref(false)

async function loadScripts() {
  scriptHealth.value = await request.get<never, { lastReloadTime?: string; scripts: ScriptHealthRow[] }>(
    '/script/health',
  )
}

async function onReloadScripts() {
  reloading.value = true
  try {
    await request.post('/script/reload')
    message.success('脚本已热重载')
    await loadScripts()
  } finally {
    reloading.value = false
  }
}

onMounted(() => {
  load()
  loadScripts()
})
</script>

<template>
  <div class="nx-audit-page">
    <h2 class="nx-audit-title">发掘池审核</h2>
    <a-radio-group v-model:value="statusFilter" size="small" style="margin-bottom: 12px" @change="load">
      <a-radio-button value="">全部</a-radio-button>
      <a-radio-button value="pending">待反馈</a-radio-button>
      <a-radio-button value="liked">已喜欢</a-radio-button>
      <a-radio-button value="disliked">已不喜欢</a-radio-button>
      <a-radio-button value="removed">已下架</a-radio-button>
    </a-radio-group>

    <a-table
      :data-source="items"
      :loading="loading"
      row-key="id"
      size="small"
      :pagination="{ current, total, pageSize: 10 }"
      @change="(pager: { current: number }) => { current = pager.current; load() }"
    >
      <a-table-column title="ID" data-index="id" :width="64" />
      <a-table-column title="用户" data-index="userId" :width="72" />
      <a-table-column title="标题" data-index="title" ellipsis />
      <a-table-column title="类型" data-index="searchType" :width="90" />
      <a-table-column title="状态" :width="90">
        <template #default="{ record }">
          <a-tag :color="record.status === 'removed' ? 'red' : 'blue'">
            {{ STATUS_LABELS[record.status] || record.status }}
          </a-tag>
        </template>
      </a-table-column>
      <a-table-column title="操作" :width="110">
        <template #default="{ record }">
          <a-button v-if="record.status !== 'removed'" size="small" danger @click="onModerate(record, true)">
            下架
          </a-button>
          <a-button v-else size="small" @click="onModerate(record, false)">恢复</a-button>
        </template>
      </a-table-column>
    </a-table>

    <h2 class="nx-audit-title" style="margin-top: 32px">脚本源健康记录</h2>
    <div class="nx-script-head">
      <span class="nx-lib-tag">
        最近重载：{{ scriptHealth?.lastReloadTime?.slice(0, 19).replace('T', ' ') || '未知' }}
      </span>
      <a-button size="small" :loading="reloading" @click="onReloadScripts">
        <reload-outlined /> 热重载脚本
      </a-button>
    </div>
    <a-table
      :data-source="scriptHealth?.scripts ?? []"
      row-key="name"
      size="small"
      :pagination="false"
    >
      <a-table-column title="脚本" data-index="name" :width="110" />
      <a-table-column title="展示名" data-index="displayName" />
      <a-table-column title="类型" data-index="searchType" :width="100" />
      <a-table-column title="位置" data-index="location" ellipsis />
      <a-table-column title="连续失败" :width="90">
        <template #default="{ record }">
          <a-tag :color="record.failureCount >= 3 ? 'red' : record.failureCount > 0 ? 'orange' : 'green'">
            {{ record.failureCount }}
          </a-tag>
        </template>
      </a-table-column>
      <a-table-column title="需凭据" :width="80">
        <template #default="{ record }">
          {{ record.requiresAuth ? '是' : '否' }}
        </template>
      </a-table-column>
    </a-table>
  </div>
</template>

<style scoped>
.nx-audit-page {
  max-width: 1000px;
  margin: 0 auto;
  padding: 24px 16px 48px;
}
.nx-audit-title {
  font-size: 16px;
  font-weight: 600;
  margin: 0 0 12px;
}
.nx-script-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}
</style>
