<script setup lang="ts">
// 管理后台 · 数据源与同步：开关状态 + 手动全量同步 + 敏感词热更新
import { onMounted, ref } from 'vue'
import { message, Modal } from 'ant-design-vue'
import request from '../../api/request'
import { useAuthStore } from '../../stores/auth'
import { useRouter } from 'vue-router'

const router = useRouter()
const auth = useAuthStore()

interface SyncStatus {
  dualWrite: boolean
  incSyncEnabled: boolean
  incWindowMinutes: number
  incBatchSize: number
}

const status = ref<SyncStatus | null>(null)
const wordCount = ref(0)
const syncing = ref(false)

const SOURCE_CARDS = [
  { type: 'web', label: '网页结果', icon: '🌐', desc: 'Bing / 百度 / 搜狗 三引擎爬虫聚合' },
  { type: 'post', label: '帖子', icon: '📝', desc: 'Elasticsearch 全文检索' },
  { type: 'user', label: '用户', icon: '👤', desc: 'MySQL 模糊匹配' },
  { type: 'picture', label: '图片', icon: '🖼', desc: '必应图片实时爬取' },
]

async function load() {
  if (!auth.isAdmin()) {
    message.warning('仅管理员可访问')
    router.push('/')
    return
  }
  status.value = await request.get<never, SyncStatus>('/sync/status')
}

async function onFullSync() {
  Modal.confirm({
    title: '全量同步',
    content: '将把 MySQL 中全部帖子重建写入 ES，执行期间搜索可能出现短暂延迟。确认执行？',
    async onOk() {
      syncing.value = true
      try {
        const total = await request.post<never, number>('/sync/full')
        message.success(`全量同步完成，共 ${total} 条`)
      } finally {
        syncing.value = false
      }
    },
  })
}

async function onReloadWords() {
  wordCount.value = await request.post<never, number>('/sync/reload/words')
  message.success(`敏感词库已更新（${wordCount.value} 词）`)
}

onMounted(load)
</script>

<template>
  <div class="nx-admin-page">
    <h2>数据源管理</h2>

    <!-- 已注册数据源卡片列表 -->
    <div class="nx-ds-grid">
      <div v-for="source in SOURCE_CARDS" :key="source.type" class="nx-ds-card nx-fade-up">
        <span class="nx-ds-icon">{{ source.icon }}</span>
        <div>
          <p class="nx-ds-name">{{ source.label }}</p>
          <p class="nx-ds-desc">{{ source.desc }}</p>
        </div>
        <span class="nx-ds-status">● 已注册</span>
      </div>
    </div>

    <!-- 同步方案状态 -->
    <h3>数据同步状态</h3>
    <div v-if="status" class="nx-sync-card">
      <p>双写：<a-tag :color="status.dualWrite ? 'green' : 'default'">
        {{ status.dualWrite ? '开启' : '关闭' }}</a-tag></p>
      <p>定时增量：<a-tag :color="status.incSyncEnabled ? 'green' : 'default'">
        {{ status.incSyncEnabled ? '开启' : '关闭' }}</a-tag>
        （窗口 {{ status.incWindowMinutes }} 分钟 / 批量 {{ status.incBatchSize }} 条）</p>
      <p>Logstash：独立进程运行，见 doc/logstash/logstash.conf</p>
    </div>

    <div class="nx-ds-actions">
      <a-button type="primary" danger :loading="syncing" @click="onFullSync">全量同步 MySQL → ES</a-button>
      <a-button @click="onReloadWords">热更新敏感词库</a-button>
    </div>
  </div>
</template>

<style scoped>
.nx-admin-page {
  max-width: 1200px;
  margin: 0 auto;
  padding: 24px 16px 48px;
}
.nx-ds-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 16px;
  margin-bottom: 24px;
}
@media (max-width: 768px) {
  .nx-ds-grid {
    grid-template-columns: 1fr;
  }
}
.nx-ds-card {
  display: flex;
  align-items: center;
  gap: 12px;
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  padding: 16px;
}
.nx-ds-icon {
  font-size: 24px;
}
.nx-ds-name {
  margin: 0;
  font-weight: 600;
}
.nx-ds-desc {
  margin: 2px 0 0;
  color: var(--nx-text-3);
  font-size: 12px;
}
.nx-ds-status {
  margin-left: auto;
  color: var(--nx-success);
  font-size: 12px;
}
.nx-sync-card {
  background: var(--nx-surface);
  border-radius: var(--nx-radius-card);
  padding: 16px 24px;
  margin-bottom: 24px;
}
.nx-sync-card p {
  margin: 8px 0;
}
.nx-ds-actions {
  display: flex;
  gap: 12px;
}
</style>
