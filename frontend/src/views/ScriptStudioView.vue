<script setup lang="ts">
// 脚本工坊（A4.1 P6）：发起 AI 开发任务、查看进度与修订、启用私有源、管理凭据
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { message } from 'ant-design-vue'
import {
  applyRevision,
  cancelScriptTask,
  createScriptTask,
  deleteCredential,
  deleteRevision,
  getScriptRevision,
  getSourceContent,
  listCredentialHosts,
  listMyScriptSources,
  listScriptRevisions,
  listScriptTasks,
  requestPublicRevision,
  retryScriptTask,
  deleteScriptSource,
  saveCredential,
  updateSourceContent,
  updateSourceImageProxy,
  updateSourceStatus,
  updateSourceVisibility,
  type ScriptDevTaskVO,
  type ScriptRevisionVO,
  type ScriptSourceVO,
} from '../api/script'
import { useAuthStore } from '../stores/auth'

const authStore = useAuthStore()
const activeTab = ref('create')

// ---------- 展示辅助 ----------
/** 后端 LocalDateTime 形如 2026-11-17T10:20:30，这里只展示到分钟 */
function formatTime(value?: string) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

/** 从站点地址取主机名，作为比任务号更好认的标题 */
function hostOf(url?: string) {
  if (!url) return '—'
  try {
    return new URL(url).host
  } catch {
    return url
  }
}

/** 只有本人或管理员能改这个源 */
function canEdit(source: ScriptSourceVO) {
  return authStore.isAdmin() || (source.ownerUserId != null && source.ownerUserId === authStore.loginUser?.id)
}

// ---------- 发起任务 ----------
const form = reactive({ kind: 'NEW', sourceScriptName: '', targetUrl: '', requirement: '', visibility: 'PRIVATE' })
const submitting = ref(false)

/** 切到修复模式时加载自己的源，供选择要修复的脚本 */
watch(
  () => form.kind,
  (kind) => {
    if (kind === 'FIX' && !sources.value.length) loadSources()
  },
)

async function onCreate() {
  if (form.kind === 'FIX' && !form.sourceScriptName) {
    message.warning('请选择要修复的脚本')
    return
  }
  if (!form.targetUrl.trim()) {
    message.warning('请填写目标站点地址')
    return
  }
  submitting.value = true
  try {
    const task = await createScriptTask({ ...form, targetUrl: form.targetUrl.trim() })
    message.success(`已提交任务 ${task.taskNo}`)
    form.targetUrl = ''
    form.requirement = ''
    form.sourceScriptName = ''
    activeTab.value = 'tasks'
    taskPage.value = 1
    await loadTasks()
    startPolling()
  } finally {
    submitting.value = false
  }
}

// ---------- 我的任务 ----------
const tasks = ref<ScriptDevTaskVO[]>([])
const taskTotal = ref(0)
const taskPage = ref(1)
const taskLoading = ref(false)

async function loadTasks() {
  taskLoading.value = true
  try {
    const res = await listScriptTasks({ current: taskPage.value, pageSize: 10 })
    tasks.value = res.records ?? []
    taskTotal.value = Number(res.total)
  } finally {
    taskLoading.value = false
  }
}

const hasActiveTask = computed(() =>
  tasks.value.some((t) => t.status === 'QUEUED' || t.status === 'RUNNING'),
)

/** 取消排队中/执行中的任务（取消为终态，可清除卡住的任务并释放并发配额） */
async function onCancelTask(task: ScriptDevTaskVO) {
  const ok = await cancelScriptTask(task.id)
  if (ok) {
    message.success('任务已取消')
  } else {
    message.warning('取消失败：任务可能已结束，请刷新查看')
  }
  await loadTasks()
}

/** 重新开始失败/已取消的任务（复用原参数重新入队） */
async function onRetryTask(task: ScriptDevTaskVO) {
  const ok = await retryScriptTask(task.id)
  if (!ok) {
    message.warning('无法重新开始：任务状态已变化，请刷新查看')
    await loadTasks()
    return
  }
  message.success('已重新开始，稍后查看进度')
  taskPage.value = 1
  await loadTasks()
  startPolling()
}

// ---------- 我的修订 ----------
const revisions = ref<ScriptRevisionVO[]>([])
const revisionTotal = ref(0)
const revisionPage = ref(1)
const revisionLoading = ref(false)

async function loadRevisions() {
  revisionLoading.value = true
  try {
    const res = await listScriptRevisions({ current: revisionPage.value, pageSize: 10 })
    revisions.value = res.records ?? []
    revisionTotal.value = Number(res.total)
  } finally {
    revisionLoading.value = false
  }
}

// ---------- 我的源 ----------
const sources = ref<ScriptSourceVO[]>([])
async function loadSources() {
  sources.value = await listMyScriptSources()
}

/** 可见性开关：公开/私有随时可改，改完立即重新装载注册表 */
async function onToggleVisibility(source: ScriptSourceVO, checked: boolean) {
  try {
    await updateSourceVisibility(source.id, checked ? 'PUBLIC' : 'PRIVATE')
    message.success(checked ? '已设为公开，所有人都能看到这个源' : '已设为私有，仅自己可见')
  } finally {
    await loadSources()
  }
}

/** 停用后搜索不再加载该源；启用后立即重新参与搜索，不需要重新开发 */
async function onToggleSourceStatus(source: ScriptSourceVO) {
  const next = source.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  try {
    await updateSourceStatus(source.id, next)
    message.success(next === 'DISABLED'
      ? '已停用，搜索不再使用该源'
      : '已启用，源将重新参与搜索')
  } finally {
    await loadSources()
  }
}

/** 删除源是硬删除，只有确认后才调用；删除后需要重新开发才能恢复 */
async function onDeleteSource(source: ScriptSourceVO) {
  await deleteScriptSource(source.id)
  message.success('源已删除')
  await loadSources()
}

/** 图片代理开关：整个脚本返回的图片统一走服务端代理 */
async function onToggleProxy(source: ScriptSourceVO, checked: boolean) {
  try {
    await updateSourceImageProxy(source.id, { imageProxy: checked })
    message.success(checked ? '已开启图片代理：该脚本返回的图片统一走服务端代理' : '已关闭图片代理：图片直接加载')
  } finally {
    await loadSources()
  }
}

// ---------- 脚本内容 ----------
const scriptVisible = ref(false)
const scriptSource = ref<ScriptSourceVO | null>(null)
const scriptText = ref('')
const scriptSaving = ref(false)

async function openScriptEditor(source: ScriptSourceVO) {
  const detail = await getSourceContent(source.id)
  scriptSource.value = source
  scriptText.value = detail.content
  scriptVisible.value = true
}

async function onSaveScript() {
  if (!scriptSource.value) return
  if (!scriptText.value.trim()) {
    message.warning('脚本内容不能为空')
    return
  }
  scriptSaving.value = true
  try {
    await updateSourceContent(scriptSource.value.id, scriptText.value)
    message.success('脚本已保存并重新加载')
    scriptVisible.value = false
    await loadSources()
  } finally {
    scriptSaving.value = false
  }
}

// ---------- 图片代理高级配置 ----------
const proxyVisible = ref(false)
const proxySource = ref<ScriptSourceVO | null>(null)
const proxyText = ref('')
const proxySaving = ref(false)

function openProxyEditor(source: ScriptSourceVO) {
  proxySource.value = source
  proxyText.value = (source.imageProxyHosts ?? []).join('\n')
  proxyVisible.value = true
}

async function onSaveProxy() {
  if (!proxySource.value) return
  proxySaving.value = true
  try {
    const hosts = proxyText.value
      .split(/\r?\n/)
      .map((line) => line.trim())
      .filter(Boolean)
    await updateSourceImageProxy(proxySource.value.id, { imageProxyHosts: hosts })
    message.success('图片代理配置已保存，脚本已重新加载')
    proxyVisible.value = false
    await loadSources()
  } finally {
    proxySaving.value = false
  }
}

// ---------- 修订动作 ----------
async function onApply(revision: ScriptRevisionVO) {
  await applyRevision(revision.id)
  message.success(`已启用「${revision.displayName || revision.scriptName}」，现在可以搜索到它了`)
  await Promise.all([loadRevisions(), loadSources()])
}

async function onRequestPublic(revision: ScriptRevisionVO) {
  await requestPublicRevision(revision.id)
  message.success('已申请公开，等待管理员审核')
  await loadRevisions()
}

async function onDelete(revision: ScriptRevisionVO) {
  await deleteRevision(revision.id)
  message.success('已删除')
  await loadRevisions()
}

// ---------- 修订详情 ----------
const detailVisible = ref(false)
const detailRevision = ref<ScriptRevisionVO | null>(null)
async function openDetail(revision: ScriptRevisionVO) {
  detailRevision.value = await getScriptRevision(revision.id)
  detailVisible.value = true
}

// ---------- 凭据 ----------
const hosts = ref<string[]>([])
const newCred = reactive({ host: '', credential: '' })
async function loadHosts() {
  hosts.value = await listCredentialHosts()
}
async function onSaveCredential() {
  if (!newCred.host.trim() || !newCred.credential.trim()) {
    message.warning('请填写主机与凭据')
    return
  }
  await saveCredential({ host: newCred.host.trim(), credential: newCred.credential.trim() })
  message.success('凭据已加密保存')
  newCred.host = ''
  newCred.credential = ''
  await loadHosts()
}
async function onDeleteCredential(host: string) {
  await deleteCredential(host)
  message.success('已删除')
  await loadHosts()
}

// ---------- 轮询 ----------
let timer: number | undefined
function startPolling() {
  if (timer) return
  timer = window.setInterval(async () => {
    if (activeTab.value === 'tasks' && hasActiveTask.value) {
      try {
        await loadTasks()
      } catch {
        // 单次轮询失败静默，下一轮重试；不产生未处理拒绝
      }
    }
  }, 5000)
}

function statusColor(status: string) {
  if (['SUCCEEDED', 'APPLIED', 'READY_TO_APPLY', 'ACTIVE', 'SAFE', 'PASS'].includes(status)) return 'green'
  if (['FAILED', 'REJECTED', 'STATIC_FAILED', 'AI_REJECTED', 'TEST_FAILED', 'QUALITY_FAILED', 'DISABLED', 'UNSAFE'].includes(status)) return 'red'
  if (['PENDING_ADMIN', 'RUNNING'].includes(status)) return 'orange'
  return 'default'
}

onMounted(async () => {
  // 各加载互相隔离：任一失败也不阻断轮询启动（否则运行中任务永远不刷新）
  await Promise.allSettled([authStore.ensureLoaded(), loadTasks(), loadRevisions(), loadHosts(), loadSources()])
  startPolling()
})
onUnmounted(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="nx-studio">
    <div class="nx-studio-inner">
      <p class="nx-eyebrow">脚本工坊 · Script Studio</p>
      <h1 class="nx-studio-title">让 AI 为你<span class="nx-seal">接入新的数据源</span>。</h1>
      <p class="nx-studio-lede">
        说出目标网站与需求，AI 会生成/修复抓取脚本，并自动经过静态扫描、安全审核、沙箱实测与质量校验；
        私有源完成后可自助启用，公开需管理员审核。
      </p>

      <a-tabs v-model:activeKey="activeTab" class="nx-tabs">
        <a-tab-pane key="create" tab="发起任务">
          <a-form layout="vertical" class="nx-form">
            <a-form-item label="任务类型">
              <a-radio-group v-model:value="form.kind">
                <a-radio-button value="NEW">接入新源</a-radio-button>
                <a-radio-button value="FIX">修复失效源</a-radio-button>
              </a-radio-group>
            </a-form-item>
            <a-form-item v-if="form.kind === 'FIX'" label="要修复的脚本" required>
              <a-select
                v-model:value="form.sourceScriptName"
                placeholder="选择自己的一个脚本源进行原地修复"
                :options="sources.map((s) => ({ label: `${s.scriptName}（${s.searchType}）`, value: s.scriptName }))"
                show-search
                option-filter-prop="label"
              />
            </a-form-item>
            <a-form-item label="目标站点地址" required>
              <a-input v-model:value="form.targetUrl" placeholder="https://example.com" />
            </a-form-item>
            <a-form-item label="需求描述">
              <a-textarea
                v-model:value="form.requirement"
                :rows="3"
                placeholder="要抓什么内容、支持哪些筛选（如 cosplay 图集，按角色标签筛选）"
              />
            </a-form-item>
            <a-form-item label="可见性">
              <a-radio-group v-model:value="form.visibility">
                <a-radio-button value="PRIVATE">私有（默认）</a-radio-button>
                <a-radio-button value="PUBLIC">公开（需管理员审核）</a-radio-button>
              </a-radio-group>
            </a-form-item>
            <a-button type="primary" :loading="submitting" @click="onCreate">提交开发任务</a-button>
          </a-form>
        </a-tab-pane>

        <a-tab-pane key="tasks" tab="我的任务">
          <div class="nx-bar">
            <span class="nx-eyebrow">共 {{ taskTotal }} 个任务</span>
            <a-button size="small" @click="loadTasks">刷新</a-button>
          </div>
          <a-table
            :data-source="tasks"
            :loading="taskLoading"
            row-key="id"
            size="small"
            :pagination="{ current: taskPage, total: taskTotal, pageSize: 10 }"
            @change="(p: { current: number }) => { taskPage = p.current; loadTasks() }"
          >
            <a-table-column title="站点" key="site">
              <template #default="{ record }">
                <div class="nx-cell-main" :title="record.targetUrl">{{ hostOf(record.targetUrl) }}</div>
                <div class="nx-cell-sub" :title="record.taskNo">{{ record.taskNo }}</div>
              </template>
            </a-table-column>
            <a-table-column title="类型" key="kind" width="76">
              <template #default="{ record }">{{ record.kind === 'FIX' ? '修复' : '新建' }}</template>
            </a-table-column>
            <a-table-column title="状态" key="status" width="110">
              <template #default="{ record }">
                <a-tag :color="statusColor(record.status)">{{ record.status }}</a-tag>
              </template>
            </a-table-column>
            <a-table-column title="阶段" key="stage" width="150">
              <template #default="{ record }">
                {{ record.stage || '—' }}
                <span v-if="record.roundNo" class="nx-cell-sub"> · 第 {{ record.roundNo }} 轮</span>
              </template>
            </a-table-column>
            <a-table-column title="提交时间" key="time" width="140">
              <template #default="{ record }">{{ formatTime(record.createTime) }}</template>
            </a-table-column>
            <a-table-column title="说明" key="msg">
              <template #default="{ record }">{{ record.errorMessage || '—' }}</template>
            </a-table-column>
            <a-table-column title="操作" key="actions" width="100">
              <template #default="{ record }">
                <a-popconfirm
                  v-if="record.status === 'QUEUED' || record.status === 'RUNNING'"
                  title="确认取消该任务？"
                  @confirm="onCancelTask(record)"
                >
                  <a-button type="link" size="small" danger>取消</a-button>
                </a-popconfirm>
                <a-popconfirm
                  v-else-if="record.status === 'FAILED' || record.status === 'CANCELED'"
                  title="确认重新开始该任务？"
                  @confirm="onRetryTask(record)"
                >
                  <a-button type="link" size="small">重新开始</a-button>
                </a-popconfirm>
                <span v-else>—</span>
              </template>
            </a-table-column>
          </a-table>
        </a-tab-pane>

        <a-tab-pane key="revisions" tab="我的修订">
          <div class="nx-bar">
            <span class="nx-eyebrow">共 {{ revisionTotal }} 个修订</span>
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
            <a-table-column title="脚本" key="script">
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
            <a-table-column title="轮次" data-index="roundNo" key="roundNo" width="64" />
            <a-table-column title="状态" key="status" width="110">
              <template #default="{ record }">
                <a-tag :color="statusColor(record.status)">{{ record.status }}</a-tag>
              </template>
            </a-table-column>
            <a-table-column title="阶段结果" key="reports">
              <template #default="{ record }">
                <span class="nx-num nx-reports">
                  静态 {{ record.staticStatus || '—' }} / 审核 {{ record.aiReviewStatus || '—' }} /
                  测试 {{ record.testStatus || '—' }} / 质量 {{ record.qualityStatus || '—' }}
                </span>
              </template>
            </a-table-column>
            <a-table-column title="创建时间" key="time" width="140">
              <template #default="{ record }">{{ formatTime(record.createTime) }}</template>
            </a-table-column>
            <a-table-column title="操作" key="actions" width="190">
              <template #default="{ record }">
                <a-button type="link" size="small" @click="openDetail(record)">详情</a-button>
                <a-button
                  v-if="record.status === 'READY_TO_APPLY'"
                  type="link"
                  size="small"
                  @click="onApply(record)"
                >启用</a-button>
                <a-button
                  v-if="record.status === 'READY_TO_APPLY'"
                  type="link"
                  size="small"
                  @click="onRequestPublic(record)"
                >申请公开</a-button>
                <a-popconfirm
                  v-if="record.status !== 'APPLIED'"
                  title="确认删除该修订？"
                  @confirm="onDelete(record)"
                >
                  <a-button type="link" size="small" danger>删除</a-button>
                </a-popconfirm>
              </template>
            </a-table-column>
          </a-table>
        </a-tab-pane>

        <a-tab-pane key="sources" tab="我的源">
          <p class="nx-hint">开关改完立即生效：可见性控制谁能看到这个源，图片代理控制该脚本返回的图片是否由服务端代拉。</p>
          <a-table :data-source="sources" row-key="id" size="small" :pagination="false">
            <a-table-column title="脚本" key="script">
              <template #default="{ record }">
                <div class="nx-cell-main">{{ record.displayName || record.scriptName }}</div>
                <div class="nx-cell-sub">{{ record.scriptName }}</div>
              </template>
            </a-table-column>
            <a-table-column title="类型" data-index="searchType" key="searchType" width="100" />
            <a-table-column title="可见性" key="visibility" width="100">
              <template #default="{ record }">
                <a-switch
                  :checked="record.visibility === 'PUBLIC'"
                  checked-children="公开"
                  un-checked-children="私有"
                  :disabled="!canEdit(record)"
                  @change="(checked: boolean | string | number) => onToggleVisibility(record, Boolean(checked))"
                />
              </template>
            </a-table-column>
            <a-table-column title="图片代理" key="imageProxy" width="100">
              <template #default="{ record }">
                <a-switch
                  :checked="!!record.imageProxy"
                  checked-children="代理"
                  un-checked-children="直连"
                  :disabled="!canEdit(record)"
                  @change="(checked: boolean | string | number) => onToggleProxy(record, Boolean(checked))"
                />
              </template>
            </a-table-column>
            <a-table-column title="状态" key="status" width="100">
              <template #default="{ record }">
                <a-tag :color="statusColor(record.status)">{{ record.status }}</a-tag>
              </template>
            </a-table-column>
            <a-table-column title="操作" key="actions" width="280">
              <template #default="{ record }">
                <a-button type="link" size="small" :disabled="!canEdit(record)" @click="openScriptEditor(record)">
                  查看脚本
                </a-button>
                <a-button type="link" size="small" :disabled="!canEdit(record)" @click="openProxyEditor(record)">
                  高级
                </a-button>
                <a-button
                  type="link"
                  size="small"
                  :disabled="!canEdit(record)"
                  @click="onToggleSourceStatus(record)"
                >
                  {{ record.status === 'ACTIVE' ? '停用' : '启用' }}
                </a-button>
                <a-popconfirm
                  v-if="canEdit(record)"
                  title="删除后需要重新开发才能恢复，确认删除该源？"
                  @confirm="onDeleteSource(record)"
                >
                  <a-button type="link" size="small" danger>删除</a-button>
                </a-popconfirm>
              </template>
            </a-table-column>
          </a-table>
        </a-tab-pane>

        <a-tab-pane key="credentials" tab="凭据">
          <p class="nx-hint">为需要登录的源（如 pixiv）配置凭据；服务端加密存储，按 host 注入，永不回传明文。</p>
          <div class="nx-cred-form">
            <a-input v-model:value="newCred.host" placeholder="主机，如 www.pixiv.net" />
            <a-input-password v-model:value="newCred.credential" placeholder="凭据（如 Cookie）" />
            <a-button type="primary" @click="onSaveCredential">保存</a-button>
          </div>
          <div class="nx-cred-list">
            <a-tag v-for="host in hosts" :key="host" closable @close="onDeleteCredential(host)">{{ host }}</a-tag>
            <a-empty v-if="!hosts.length" description="尚未配置凭据" />
          </div>
        </a-tab-pane>
      </a-tabs>
    </div>

    <a-modal v-model:open="detailVisible" title="修订详情" width="760px" :footer="null">
      <template v-if="detailRevision">
        <p class="nx-num">
          脚本：{{ detailRevision.displayName || detailRevision.scriptName }}
          （{{ detailRevision.scriptName }}）
        </p>
        <p class="nx-num">
          所属任务：{{ hostOf(detailRevision.targetUrl) }} · {{ detailRevision.taskNo || '—' }}
        </p>
        <p class="nx-num">状态：{{ detailRevision.status }} ｜ 创建时间：{{ formatTime(detailRevision.createTime) }}</p>
        <p class="nx-eyebrow">脚本内容</p>
        <pre class="nx-code">{{ detailRevision.content }}</pre>
        <p class="nx-eyebrow">各阶段报告</p>
        <pre class="nx-code">静态：{{ detailRevision.staticReport }}
审核：{{ detailRevision.aiReviewReport }}
测试：{{ detailRevision.testReport }}
质量：{{ detailRevision.qualityReport }}</pre>
      </template>
    </a-modal>

    <a-modal
      v-model:open="scriptVisible"
      title="脚本内容"
      width="860px"
      :confirm-loading="scriptSaving"
      ok-text="保存并重载"
      cancel-text="关闭"
      @ok="onSaveScript"
    >
      <p class="nx-num">
        {{ scriptSource?.displayName || scriptSource?.scriptName }}
        <span class="nx-cell-sub">{{ scriptSource?.scriptName }}</span>
      </p>
      <p class="nx-hint">保存前会跑一遍静态扫描；脚本名不可改，保存后立即热重载。</p>
      <a-textarea v-model:value="scriptText" :rows="20" class="nx-script-editor" spellcheck="false" />
    </a-modal>

    <a-modal
      v-model:open="proxyVisible"
      title="图片代理高级配置"
      :confirm-loading="proxySaving"
      ok-text="保存"
      cancel-text="取消"
      @ok="onSaveProxy"
    >
      <p class="nx-hint">
        通常直接用列表里的「图片代理」开关即可。只有图片主机和 Referer 站点不同域时才需要在这里补：
        每行一条，格式为 图片主机 或 图片主机=Referer站点主机，例如 i.pximg.net=www.pixiv.net。
      </p>
      <a-textarea
        v-model:value="proxyText"
        :rows="5"
        placeholder="i.pximg.net=www.pixiv.net"
      />
      <p class="nx-hint">脚本：{{ proxySource?.scriptName }}</p>
    </a-modal>
  </div>
</template>

<style scoped>
.nx-studio {
  padding: 32px 20px 72px;
}
.nx-studio-inner {
  max-width: 1040px;
  margin: 0 auto;
}
.nx-studio-title {
  font-family: var(--nx-font-display);
  font-weight: 700;
  font-size: clamp(24px, 3.6vw, 38px);
  line-height: 1.25;
  margin: 12px 0 0;
  color: var(--nx-ink);
}
.nx-seal {
  color: var(--nx-seal);
}
.nx-studio-lede {
  max-width: 720px;
  margin: 14px 0 8px;
  color: var(--nx-ink-2);
  font-size: 14px;
}
.nx-tabs {
  margin-top: 12px;
}
.nx-form {
  max-width: 560px;
}
.nx-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.nx-reports {
  font-size: 12px;
  color: var(--nx-ink-3);
}
.nx-hint {
  color: var(--nx-ink-3);
  font-size: 13px;
  margin: 0 0 14px;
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
.nx-script-editor {
  font-family: var(--nx-font-mono);
  font-size: 12px;
  line-height: 1.6;
}
.nx-cred-form {
  display: grid;
  grid-template-columns: 1fr 1fr auto;
  gap: 12px;
  max-width: 720px;
  margin-bottom: 18px;
}
.nx-cred-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.nx-code {
  background: var(--nx-surface);
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-sm);
  padding: 12px;
  max-height: 280px;
  overflow: auto;
  font-family: var(--nx-font-mono);
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-all;
}
@media (max-width: 720px) {
  .nx-cred-form {
    grid-template-columns: 1fr;
  }
}
</style>

