<script setup lang="ts">
// 脚本审核台（A4.1 P6，admin）：公开申请审核（AI 复审辅助）+ 脚本源禁用/启用
import { onMounted, ref } from 'vue'
import { message } from 'ant-design-vue'
import {
  adminAiReview,
  adminApprove,
  adminDisableSource,
  adminEnableSource,
  adminListRevisions,
  adminListSources,
  adminReject,
  adminRevisionDetail,
  type ScriptRevisionDetailVO,
  type ScriptRevisionVO,
  type ScriptSourceVO,
} from '../../api/script'
import { getEgressAllowlist, saveEgressAllowlist } from '../../api/egress'

const activeTab = ref('pending')

/** 后端 LocalDateTime 形如 2026-11-17T10:20:30，这里只展示到分钟 */
function formatTime(value?: string) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

function hostOf(url?: string) {
  if (!url) return '—'
  try {
    return new URL(url).host
  } catch {
    return url
  }
}

// ---------- 修订 ----------
const revisions = ref<ScriptRevisionVO[]>([])
const revisionTotal = ref(0)
const revisionPage = ref(1)
const revisionLoading = ref(false)
const statusFilter = ref('PENDING_ADMIN')

async function loadRevisions() {
  revisionLoading.value = true
  try {
    const res = await adminListRevisions({
      current: revisionPage.value,
      pageSize: 10,
      status: statusFilter.value || undefined,
    })
    revisions.value = res.records ?? []
    revisionTotal.value = Number(res.total)
  } finally {
    revisionLoading.value = false
  }
}

async function onAiReview(revision: ScriptRevisionVO) {
  const verdict = await adminAiReview(revision.id)
  message.info(verdict.safe ? 'AI 复审：安全' : `AI 复审：不安全（${(verdict.reasons || []).join('；')}）`)
  await loadRevisions()
}

async function onApprove(revision: ScriptRevisionVO) {
  await adminApprove(revision.id)
  message.success(`已放行「${revision.scriptName}」，全员可用`)
  await loadRevisions()
}

async function onReject(revision: ScriptRevisionVO) {
  await adminReject(revision.id, '管理员驳回')
  message.success('已驳回')
  await loadRevisions()
}

// ---------- 详情 ----------
const detailVisible = ref(false)
const detail = ref<ScriptRevisionDetailVO | null>(null)
async function openDetail(revision: ScriptRevisionVO) {
  detail.value = await adminRevisionDetail(revision.id)
  detailVisible.value = true
}

// ---------- 源 ----------
const sources = ref<ScriptSourceVO[]>([])
const sourceTotal = ref(0)
const sourcePage = ref(1)
const sourceLoading = ref(false)
async function loadSources() {
  sourceLoading.value = true
  try {
    const res = await adminListSources({ current: sourcePage.value, pageSize: 10 })
    sources.value = res.records ?? []
    sourceTotal.value = Number(res.total)
  } finally {
    sourceLoading.value = false
  }
}
async function onToggleSource(source: ScriptSourceVO) {
  if (source.status === 'ACTIVE') {
    await adminDisableSource(source.id)
    message.success('已禁用')
  } else {
    await adminEnableSource(source.id)
    message.success('已启用')
  }
  await loadSources()
}

// ---------- 出网白名单 ----------
const egressHosts = ref<string[]>([])
const egressInput = ref('')
const egressSaving = ref(false)

async function loadEgress() {
  egressHosts.value = await getEgressAllowlist()
}

async function saveEgress(next: string[]) {
  if (egressSaving.value) return
  egressSaving.value = true
  try {
    egressHosts.value = await saveEgressAllowlist(next)
    message.success('出网白名单已更新')
  } finally {
    egressSaving.value = false
  }
}

async function addEgressHost() {
  const host = egressInput.value.trim().toLowerCase()
  if (!host) return
  if (egressHosts.value.includes(host)) {
    message.warning('该域名已在白名单中')
    return
  }
  await saveEgress([...egressHosts.value, host])
  egressInput.value = ''
}

async function removeEgressHost(host: string) {
  await saveEgress(egressHosts.value.filter((item) => item !== host))
}

function statusColor(status: string) {
  if (['APPLIED', 'ACTIVE', 'SAFE', 'PASS', 'READY_TO_APPLY'].includes(status)) return 'green'
  if (['REJECTED', 'FAILED', 'STATIC_FAILED', 'AI_REJECTED', 'TEST_FAILED', 'QUALITY_FAILED', 'DISABLED', 'UNSAFE'].includes(status)) return 'red'
  if (['PENDING_ADMIN', 'RUNNING'].includes(status)) return 'orange'
  return 'default'
}

onMounted(async () => {
  await Promise.all([loadRevisions(), loadSources(), loadEgress()])
})
</script>

<template>
  <div class="nx-admin-script">
    <div class="nx-inner">
      <p class="nx-eyebrow">脚本审核 · Script Review</p>
      <h1 class="nx-title">审核 AI 产出的数据源脚本。</h1>

      <a-tabs v-model:activeKey="activeTab">
        <a-tab-pane key="pending" tab="公开申请">
          <div class="nx-bar">
            <a-radio-group v-model:value="statusFilter" @change="revisionPage = 1; loadRevisions()">
              <a-radio-button value="PENDING_ADMIN">待审核</a-radio-button>
              <a-radio-button value="">全部</a-radio-button>
            </a-radio-group>
            <a-button size="small" @click="loadRevisions">刷新</a-button>
          </div>
          <a-table
            :data-source="revisions"
            :loading="revisionLoading"
            row-key="id"
            size="small"
            :pagination="{ current: revisionPage, total: revisionTotal, pageSize: 10 }"
            @change="(p: { current: number }) => { revisionPage = p.current; loadRevisions() }"
          >
            <a-table-column title="脚本" key="scriptName">
              <template #default="{ record }">
                <div class="nx-cell-main">{{ record.displayName || record.scriptName }}</div>
                <div class="nx-cell-sub">{{ record.scriptName }}</div>
              </template>
            </a-table-column>
            <a-table-column title="所属任务" key="task">
              <template #default="{ record }">
                <div class="nx-cell-main" :title="record.targetUrl">{{ hostOf(record.targetUrl) }}</div>
                <div class="nx-cell-sub" :title="record.taskNo">{{ record.taskNo || '—' }}</div>
              </template>
            </a-table-column>
            <a-table-column title="轮次" data-index="roundNo" key="roundNo" />
            <a-table-column title="创建时间" key="time" width="140">
              <template #default="{ record }">{{ formatTime(record.createTime) }}</template>
            </a-table-column>
            <a-table-column title="状态" key="status">
              <template #default="{ record }">
                <a-tag :color="statusColor(record.status)">{{ record.status }}</a-tag>
              </template>
            </a-table-column>
            <a-table-column title="AI 审核" key="ai">
              <template #default="{ record }">
                <a-tag :color="statusColor(record.aiReviewStatus)">{{ record.aiReviewStatus || '—' }}</a-tag>
              </template>
            </a-table-column>
            <a-table-column title="操作" key="actions">
              <template #default="{ record }">
                <a-button type="link" size="small" @click="openDetail(record)">详情</a-button>
                <a-button type="link" size="small" @click="onAiReview(record)">AI 复审</a-button>
                <template v-if="record.status === 'PENDING_ADMIN'">
                  <a-button type="link" size="small" @click="onApprove(record)">放行</a-button>
                  <a-button type="link" size="small" danger @click="onReject(record)">驳回</a-button>
                </template>
              </template>
            </a-table-column>
          </a-table>
        </a-tab-pane>

        <a-tab-pane key="sources" tab="脚本源">
          <div class="nx-bar">
            <span class="nx-eyebrow">共 {{ sourceTotal }} 个源</span>
            <a-button size="small" @click="loadSources">刷新</a-button>
          </div>
          <a-table
            :data-source="sources"
            :loading="sourceLoading"
            row-key="id"
            size="small"
            :pagination="{ current: sourcePage, total: sourceTotal, pageSize: 10 }"
            @change="(p: { current: number }) => { sourcePage = p.current; loadSources() }"
          >
            <a-table-column title="脚本名" data-index="scriptName" key="scriptName" />
            <a-table-column title="类型" data-index="searchType" key="searchType" />
            <a-table-column title="可见性" key="visibility">
              <template #default="{ record }">
                <a-tag :color="record.visibility === 'PUBLIC' ? 'blue' : 'default'">{{ record.visibility }}</a-tag>
              </template>
            </a-table-column>
            <a-table-column title="状态" key="status">
              <template #default="{ record }">
                <a-tag :color="statusColor(record.status)">{{ record.status }}</a-tag>
              </template>
            </a-table-column>
            <a-table-column title="失败计数" data-index="failureCount" key="failureCount" />
            <a-table-column title="操作" key="actions">
              <template #default="{ record }">
                <a-popconfirm
                  :title="record.status === 'ACTIVE' ? '确认禁用该源？' : '确认启用该源？'"
                  @confirm="onToggleSource(record)"
                >
                  <a-button type="link" size="small" :danger="record.status === 'ACTIVE'">
                    {{ record.status === 'ACTIVE' ? '禁用' : '启用' }}
                  </a-button>
                </a-popconfirm>
              </template>
            </a-table-column>
          </a-table>
        </a-tab-pane>

        <a-tab-pane key="egress" tab="出网白名单">
          <div class="nx-bar">
            <span class="nx-eyebrow">管理员修改后立即生效</span>
            <a-button size="small" :loading="egressSaving" @click="loadEgress">刷新</a-button>
          </div>
          <div class="nx-egress-add">
            <a-input
              v-model:value="egressInput"
              placeholder="域名，如 example.com"
              :disabled="egressSaving"
              @press-enter="addEgressHost"
            />
            <a-button type="primary" :loading="egressSaving" @click="addEgressHost">添加</a-button>
          </div>
          <div class="nx-egress-tags">
            <a-tag
              v-for="host in egressHosts"
              :key="host"
              closable
              @close="removeEgressHost(host)"
            >
              {{ host }}
            </a-tag>
            <span v-if="!egressHosts.length" class="nx-eyebrow">暂无自定义域名</span>
          </div>
          <p class="nx-egress-hint">
            已启用脚本自己声明的 allowedHosts 会自动放行，无需重复添加。
          </p>
        </a-tab-pane>
      </a-tabs>
    </div>

    <a-modal v-model:open="detailVisible" title="修订详情" width="820px" :footer="null">
      <template v-if="detail">
        <p class="nx-num">脚本名：{{ detail.revision.scriptName }} ｜ 状态：{{ detail.revision.status }}</p>
        <p class="nx-eyebrow">脚本内容</p>
        <pre class="nx-code">{{ detail.revision.content }}</pre>
        <p class="nx-eyebrow">审计事件</p>
        <a-timeline>
          <a-timeline-item v-for="e in detail.events" :key="e.id">
            <span class="nx-num">{{ e.eventType }} · {{ e.status }} · {{ e.actor || 'SYSTEM' }}</span>
            <div class="nx-event-summary">{{ e.summary }}</div>
          </a-timeline-item>
        </a-timeline>
      </template>
    </a-modal>
  </div>
</template>

<style scoped>
.nx-admin-script {
  padding: 32px 20px 72px;
}
.nx-inner {
  max-width: 1080px;
  margin: 0 auto;
}
.nx-title {
  font-family: var(--nx-font-display);
  font-weight: 700;
  font-size: clamp(22px, 3.2vw, 34px);
  margin: 10px 0 8px;
  color: var(--nx-ink);
}
.nx-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.nx-cell-main {
  color: var(--nx-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-cell-sub {
  color: var(--nx-ink-3);
  font-family: var(--nx-font-mono);
  font-size: 11px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-code {
  background: var(--nx-surface);
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-sm);
  padding: 12px;
  max-height: 260px;
  overflow: auto;
  font-family: var(--nx-font-mono);
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-all;
}
.nx-event-summary {
  color: var(--nx-ink-2);
  font-size: 13px;
}
.nx-egress-add {
  display: flex;
  gap: 8px;
  max-width: 560px;
  margin-bottom: 16px;
}
.nx-egress-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  min-height: 32px;
  padding: 12px;
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-sm);
  background: var(--nx-surface);
}
.nx-egress-hint {
  margin: 10px 0 0;
  color: var(--nx-ink-3);
  font-size: 12px;
}
</style>
