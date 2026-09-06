<script setup lang="ts">
// 管理后台 · 用户管理：分页 + 创建 + 编辑角色
import { onMounted, reactive, ref } from 'vue'
import { message } from 'ant-design-vue'
import request from '../../api/request'
import type { PageResult, UserVO } from '../../api/user'
import { useAuthStore } from '../../stores/auth'
import { useRouter } from 'vue-router'

const router = useRouter()
const auth = useAuthStore()

const records = ref<UserVO[]>([])
const total = ref(0)
const loading = ref(false)
const query = reactive({ current: 1, pageSize: 10, userName: '' })
const createOpen = ref(false)
const createForm = reactive({ userAccount: '', userPassword: '', userName: '', userRole: 'user' })

async function load() {
  if (!auth.isAdmin()) {
    message.warning('仅管理员可访问')
    router.push('/')
    return
  }
  loading.value = true
  try {
    const result = await request.post<never, PageResult<UserVO>>('/user/list/page', {
      current: query.current,
      pageSize: query.pageSize,
      userName: query.userName || undefined,
    })
    records.value = result.records
    total.value = Number(result.total)
  } finally {
    loading.value = false
  }
}

async function onCreate() {
  if (!createForm.userAccount || createForm.userPassword.length < 8) {
    message.warning('账号必填，密码至少 8 位')
    return
  }
  await request.post('/user/add', { ...createForm })
  message.success('创建成功')
  createOpen.value = false
  load()
}

async function onUpdateRole(record: UserVO, role: string) {
  await request.post('/user/update', { id: record.id, userRole: role })
  message.success('角色已更新')
  load()
}

onMounted(load)
</script>

<template>
  <div class="nx-admin-page">
    <div class="nx-admin-head">
      <h2>用户管理</h2>
      <a-button type="primary" @click="createOpen = true">新建用户</a-button>
    </div>
    <div class="nx-admin-filter">
      <a-input-search
        v-model:value="query.userName"
        placeholder="按昵称搜索"
        style="max-width: 320px"
        @search="() => { query.current = 1; load() }"
      />
    </div>
    <a-table
      :columns="[
        { title: 'ID', dataIndex: 'id', width: 80 },
        { title: '昵称', dataIndex: 'userName' },
        { title: '简介', dataIndex: 'userProfile', ellipsis: true },
        { title: '角色', dataIndex: 'userRole', width: 160 },
        { title: '注册时间', dataIndex: 'createTime', width: 180 },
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
        <template v-if="column.dataIndex === 'userRole'">
          <a-select
            :value="record.userRole"
            style="width: 110px"
            :options="[
              { value: 'user', label: '用户' },
              { value: 'admin', label: '管理员' },
            ]"
            @change="(role: string) => onUpdateRole(record, role)"
          />
        </template>
      </template>
    </a-table>

    <a-modal v-model:open="createOpen" title="新建用户" @ok="onCreate">
      <a-form layout="vertical">
        <a-form-item label="账号">
          <a-input v-model:value="createForm.userAccount" />
        </a-form-item>
        <a-form-item label="密码（≥8 位）">
          <a-input-password v-model:value="createForm.userPassword" />
        </a-form-item>
        <a-form-item label="昵称">
          <a-input v-model:value="createForm.userName" />
        </a-form-item>
        <a-form-item label="角色">
          <a-select
            v-model:value="createForm.userRole"
            :options="[
              { value: 'user', label: '用户' },
              { value: 'admin', label: '管理员' },
            ]"
          />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<style scoped>
.nx-admin-page {
  max-width: 1200px;
  margin: 0 auto;
  padding: 24px 16px 48px;
}
.nx-admin-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.nx-admin-filter {
  margin-bottom: 16px;
}
</style>
