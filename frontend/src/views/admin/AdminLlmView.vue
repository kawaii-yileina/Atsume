<script setup lang="ts">
// LLM 配置（A4.1 P6，admin）：按角色配置提供商(base-url)/模型，运行时生效不重启
import { onMounted, reactive, ref } from 'vue'
import { message } from 'ant-design-vue'
import { listLlmConfigs, resetLlmConfig, saveLlmConfig, type LlmConfigVO } from '../../api/script'

const configs = ref<LlmConfigVO[]>([])
const loading = ref(false)
const modalVisible = ref(false)
const editingRole = ref('')
const editingRoleText = ref('')

const form = reactive({
  baseUrl: '',
  model: '',
  apiKey: '',
  temperature: 0.2,
  maxTokens: 4096,
  timeoutSeconds: 120,
  enabled: true,
})

async function load() {
  loading.value = true
  try {
    configs.value = await listLlmConfigs()
  } finally {
    loading.value = false
  }
}

function openEdit(config: LlmConfigVO) {
  editingRole.value = config.role
  editingRoleText.value = config.roleText || config.role
  form.baseUrl = config.baseUrl
  form.model = config.model
  form.apiKey = ''
  form.temperature = config.temperature
  form.maxTokens = config.maxTokens
  form.timeoutSeconds = config.timeoutSeconds
  form.enabled = config.enabled
  modalVisible.value = true
}

async function onSave() {
  if (!form.baseUrl.trim() || !form.model.trim()) {
    message.warning('base-url 与模型名必填')
    return
  }
  await saveLlmConfig(editingRole.value, {
    baseUrl: form.baseUrl.trim(),
    model: form.model.trim(),
    apiKey: form.apiKey.trim() || undefined,
    temperature: form.temperature,
    maxTokens: form.maxTokens,
    timeoutSeconds: form.timeoutSeconds,
    enabled: form.enabled,
  })
  message.success('已保存，运行时即时生效（无需重启）')
  modalVisible.value = false
  await load()
}

async function onReset(config: LlmConfigVO) {
  await resetLlmConfig(config.role)
  message.success('已删除覆盖，回退配置文件默认')
  await load()
}

function sourceColor(source: string) {
  if (source === 'DB') return 'green'
  if (source === 'CONFIG') return 'blue'
  return 'default'
}

onMounted(load)
</script>

<template>
  <div class="nx-llm">
    <div class="nx-inner">
      <p class="nx-eyebrow">模型配置 · LLM Config</p>
      <h1 class="nx-title">按角色配置大模型提供商。</h1>
      <p class="nx-lede">
        每个角色可独立配置 OpenAI 兼容的 base-url 与模型；保存后运行时即时生效，无需重启。
        优先级：数据库覆盖 &gt; 配置文件 &gt; nexus.ai 默认。
      </p>

      <div class="nx-bar">
        <span class="nx-eyebrow">共 {{ configs.length }} 个角色</span>
        <a-button size="small" @click="load">刷新</a-button>
      </div>

      <a-table :data-source="configs" :loading="loading" row-key="role" size="small" :pagination="false">
        <a-table-column title="角色" key="role">
          <template #default="{ record }">
            <span class="nx-role">{{ record.roleText || record.role }}</span>
            <span class="nx-num nx-role-key">{{ record.role }}</span>
          </template>
        </a-table-column>
        <a-table-column title="来源" key="source">
          <template #default="{ record }">
            <a-tag :color="sourceColor(record.source)">{{ record.source }}</a-tag>
          </template>
        </a-table-column>
        <a-table-column title="base-url" data-index="baseUrl" key="baseUrl" />
        <a-table-column title="模型" data-index="model" key="model" />
        <a-table-column title="API Key" data-index="apiKeyMasked" key="apiKeyMasked" />
        <a-table-column title="启用" key="enabled">
          <template #default="{ record }">
            <a-tag :color="record.enabled ? 'green' : 'red'">{{ record.enabled ? '启用' : '停用' }}</a-tag>
          </template>
        </a-table-column>
        <a-table-column title="操作" key="actions">
          <template #default="{ record }">
            <a-button type="link" size="small" @click="openEdit(record)">编辑</a-button>
            <a-popconfirm
              v-if="record.source === 'DB'"
              title="删除数据库覆盖并回退配置文件？"
              @confirm="onReset(record)"
            >
              <a-button type="link" size="small" danger>回退默认</a-button>
            </a-popconfirm>
          </template>
        </a-table-column>
      </a-table>
    </div>

    <a-modal v-model:open="modalVisible" :title="`配置 ${editingRoleText}`" width="560px" @ok="onSave">
      <a-form layout="vertical" class="nx-form">
        <a-form-item label="base-url（OpenAI 兼容）" required>
          <a-input v-model:value="form.baseUrl" placeholder="https://api.example.com/v1" />
        </a-form-item>
        <a-form-item label="模型名" required>
          <a-input v-model:value="form.model" placeholder="gpt-4o / glm-4.5 / deepseek-chat …" />
        </a-form-item>
        <a-form-item label="API Key（留空保留原值；首次必填）">
          <a-input-password v-model:value="form.apiKey" placeholder="sk-..." />
        </a-form-item>
        <div class="nx-form-row">
          <a-form-item label="温度">
            <a-input-number v-model:value="form.temperature" :min="0" :max="2" :step="0.1" style="width: 100%" />
          </a-form-item>
          <a-form-item label="max tokens">
            <a-input-number v-model:value="form.maxTokens" :min="1" :max="200000" style="width: 100%" />
          </a-form-item>
          <a-form-item label="超时（秒）">
            <a-input-number v-model:value="form.timeoutSeconds" :min="1" :max="600" style="width: 100%" />
          </a-form-item>
        </div>
        <a-form-item label="启用">
          <a-switch v-model:checked="form.enabled" />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<style scoped>
.nx-llm {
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
.nx-lede {
  max-width: 760px;
  color: var(--nx-ink-2);
  font-size: 14px;
  margin: 0 0 8px;
}
.nx-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 16px 0 12px;
}
.nx-role {
  font-weight: 600;
}
.nx-role-key {
  margin-left: 8px;
  font-size: 11px;
  color: var(--nx-ink-3);
}
.nx-form-row {
  display: grid;
  grid-template-columns: 1fr 1fr 1fr;
  gap: 12px;
}
@media (max-width: 720px) {
  .nx-form-row {
    grid-template-columns: 1fr;
  }
}
</style>
