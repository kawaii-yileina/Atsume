<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import {
  startCaptchaSession,
  submitCaptchaSession,
  clickCaptchaSession,
  cancelCaptchaSession,
  type CaptchaChallenge,
  type CaptchaSession,
} from '../../api/captcha'

const props = defineProps<{
  visible: boolean
  challenge: CaptchaChallenge | null
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'verified'): void
}>()

const route = useRoute()
const router = useRouter()
const startError = ref('')
const loading = ref(false)
const submitting = ref(false)
const clicking = ref(false)
const session = ref<CaptchaSession | null>(null)
const code = ref('')

async function start() {
  if (!props.challenge) return
  if (session.value) {
    try {
      await cancelCaptchaSession(session.value.id)
    } catch (error) {
      console.error('[captcha] cancel previous session failed', error)
    }
  }
  loading.value = true
  session.value = null
  code.value = ''
  startError.value = ''
  try {
    session.value = await startCaptchaSession({
      source: props.challenge.source,
      url: props.challenge.url,
    })
  } catch (error) {
    console.error('[captcha] start failed', error)
    startError.value = (error as { message?: string })?.message || '验证会话启动失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

function goLogin() {
  emit('close')
  router.push({ path: '/login', query: { redirect: route.fullPath } })
}

async function onImageClick(event: MouseEvent) {
  if (!session.value || clicking.value) return
  const img = event.currentTarget as HTMLImageElement
  const rect = img.getBoundingClientRect()
  if (!rect.width || !rect.height) return
  clicking.value = true
  try {
    session.value = await clickCaptchaSession(
      session.value.id,
      (event.clientX - rect.left) / rect.width,
      (event.clientY - rect.top) / rect.height,
    )
  } catch (error) {
    console.error('[captcha] click failed', error)
    message.error('验证页面点击失败，请重试')
  } finally {
    clicking.value = false
  }
}

async function submit(requireCode = true) {
  if (!session.value) {
    return
  }
  if (requireCode && !code.value.trim()) {
    message.warning('请输入验证码，或点击截图完成页面交互后点“完成验证”')
    return
  }
  submitting.value = true
  try {
    const result = await submitCaptchaSession(session.value.id, code.value.trim())
    session.value = result
    if (result.status === 'VERIFIED') {
      message.success('验证通过，正在重新搜索')
      emit('verified')
      emit('close')
    } else {
      message.warning(result.message || '验证码未通过，请重试')
      code.value = ''
    }
  } catch (error) {
    console.error('[captcha] submit failed', error)
    message.error('验证码提交失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}

async function close() {
  if (session.value) {
    try {
      await cancelCaptchaSession(session.value.id)
    } catch (error) {
      console.error('[captcha] cancel failed', error)
    }
  }
  session.value = null
  emit('close')
}

watch(
  () => [props.visible, props.challenge?.id],
  ([visible]) => {
    if (visible) start()
  },
)
</script>

<template>
  <a-modal
    :open="visible"
    title="需要人工验证"
    :width="1120"
    :style="{ top: '24px' }"
    :footer="null"
    :mask-closable="false"
    @cancel="close"
  >
    <div class="nx-captcha">
      <p class="nx-captcha-desc">
        站点要求人工验证。请完成验证后重新搜索；验证成功后本次搜索会携带同一浏览器会话。
      </p>
      <a-spin v-if="loading" tip="正在启动验证页面" />
      <div v-else-if="startError" class="nx-captcha-actions">
        <p class="nx-captcha-message">{{ startError }}</p>
        <a-button @click="close">关闭</a-button>
        <a-button v-if="startError.includes('登录')" type="primary" @click="goLogin">去登录</a-button>
        <a-button v-else type="primary" @click="start">重试</a-button>
      </div>
      <template v-else-if="session">
        <img
          v-if="session.imageDataUrl"
          :src="session.imageDataUrl"
          class="nx-captcha-image"
          alt="验证码"
          @click="onImageClick"
        />
        <p v-else class="nx-captcha-empty">当前页面没有可自动截取的验证码，请根据页面提示重试。</p>
        <a-input
          v-model:value="code"
          placeholder="输入验证码"
          :disabled="submitting || clicking"
          @press-enter="submit()"
        />
        <div class="nx-captcha-actions">
          <a-button @click="close">取消</a-button>
          <a-button type="primary" :loading="submitting" @click="submit(false)">完成验证</a-button>
        </div>
        <p v-if="session.message" class="nx-captcha-message">{{ session.message }}</p>
      </template>
    </div>
  </a-modal>
</template>

<style scoped>
.nx-captcha {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.nx-captcha-desc,
.nx-captcha-message,
.nx-captcha-empty {
  color: var(--nx-ink-2);
  font-size: 13px;
  line-height: 1.6;
}
.nx-captcha-image {
  display: block;
  width: 100%;
  max-height: 68vh;
  margin: 0 auto;
  object-fit: contain;
  cursor: crosshair;
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-card);
  background: #fff;
}
.nx-captcha-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
</style>
