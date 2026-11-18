<script setup lang="ts">
import { computed, nextTick, reactive, ref, watch } from 'vue'

const props = defineProps<{
  open: boolean
  src: string
}>()

const emit = defineEmits<{
  (e: 'update:open', value: boolean): void
  (e: 'confirm', file: File): void
}>()

const STAGE = 320
const stage = ref<HTMLDivElement | null>(null)
const image = ref<HTMLImageElement | null>(null)
const natural = reactive({ width: 0, height: 0 })
const zoom = ref(1)
const offset = reactive({ x: 0, y: 0 })
const dragging = ref(false)
const dragStart = reactive({ x: 0, y: 0, offsetX: 0, offsetY: 0 })

const baseScale = computed(() =>
  natural.width ? Math.max(STAGE / natural.width, STAGE / natural.height) : 1,
)
const displayWidth = computed(() => natural.width * baseScale.value * zoom.value)
const displayHeight = computed(() => natural.height * baseScale.value * zoom.value)

function reset() {
  zoom.value = 1
  offset.x = 0
  offset.y = 0
}

function clamp() {
  const maxX = Math.max(0, (displayWidth.value - STAGE) / 2)
  const maxY = Math.max(0, (displayHeight.value - STAGE) / 2)
  offset.x = Math.min(maxX, Math.max(-maxX, offset.x))
  offset.y = Math.min(maxY, Math.max(-maxY, offset.y))
}

function onImageLoad() {
  if (!image.value) return
  natural.width = image.value.naturalWidth
  natural.height = image.value.naturalHeight
  reset()
  clamp()
}

watch(
  () => [props.open, props.src],
  ([open]) => {
    if (open) {
      reset()
      nextTick(clamp)
    }
  },
)

function onPointerDown(event: PointerEvent) {
  if (!event.isPrimary) return
  dragging.value = true
  dragStart.x = event.clientX
  dragStart.y = event.clientY
  dragStart.offsetX = offset.x
  dragStart.offsetY = offset.y
  stage.value?.setPointerCapture(event.pointerId)
}

function onPointerMove(event: PointerEvent) {
  if (!dragging.value) return
  offset.x = dragStart.offsetX + event.clientX - dragStart.x
  offset.y = dragStart.offsetY + event.clientY - dragStart.y
  clamp()
}

function onPointerUp(event: PointerEvent) {
  dragging.value = false
  if (stage.value?.hasPointerCapture(event.pointerId)) {
    stage.value.releasePointerCapture(event.pointerId)
  }
}

function onZoomChange() {
  clamp()
}

function onWheel(event: WheelEvent) {
  const next = zoom.value - event.deltaY * 0.002
  zoom.value = Math.min(3, Math.max(1, Number(next.toFixed(3))))
  clamp()
}

function close() {
  emit('update:open', false)
}

function confirm() {
  const img = image.value
  if (!img || !natural.width || !natural.height) return
  const scale = baseScale.value * zoom.value
  const sx = (displayWidth.value - STAGE) / (2 * scale) - offset.x / scale
  const sy = (displayHeight.value - STAGE) / (2 * scale) - offset.y / scale
  const size = STAGE / scale
  const canvas = document.createElement('canvas')
  canvas.width = 512
  canvas.height = 512
  const context = canvas.getContext('2d')
  if (!context) return
  context.beginPath()
  context.arc(256, 256, 256, 0, Math.PI * 2)
  context.clip()
  context.drawImage(img, sx, sy, size, size, 0, 0, 512, 512)
  canvas.toBlob((blob) => {
    if (!blob) return
    emit('confirm', new File([blob], 'avatar.png', { type: 'image/png' }))
    emit('update:open', false)
  }, 'image/png')
}
</script>

<template>
  <a-modal
    :open="open"
    title="裁剪头像"
    :width="420"
    :mask-closable="false"
    :footer="null"
    @cancel="close"
  >
    <div class="nx-cropper">
      <div
        ref="stage"
        class="nx-cropper-stage"
        @pointerdown.prevent="onPointerDown"
        @pointermove.prevent="onPointerMove"
        @pointerup="onPointerUp"
        @pointercancel="onPointerUp"
        @wheel.prevent="onWheel"
      >
        <img
          ref="image"
          :src="src"
          alt=""
          draggable="false"
          :style="{
            width: `${displayWidth}px`,
            height: `${displayHeight}px`,
            transform: `translate(-50%, -50%) translate(${offset.x}px, ${offset.y}px)`,
          }"
          @load="onImageLoad"
        />
        <div class="nx-cropper-mask" />
        <div class="nx-cropper-grid" />
      </div>
      <div class="nx-cropper-zoom">
        <span>缩放</span>
        <a-slider
          v-model:value="zoom"
          :min="1"
          :max="3"
          :step="0.01"
          @change="onZoomChange"
        />
      </div>
      <div class="nx-cropper-actions">
        <a-button @click="close">取消</a-button>
        <a-button type="primary" @click="confirm">使用此区域</a-button>
      </div>
    </div>
  </a-modal>
</template>

<style scoped>
.nx-cropper {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.nx-cropper-stage {
  position: relative;
  width: 320px;
  height: 320px;
  margin: 0 auto;
  overflow: hidden;
  border-radius: 50%;
  background: #111;
  cursor: grab;
  touch-action: none;
  user-select: none;
}
.nx-cropper-stage:active {
  cursor: grabbing;
}
.nx-cropper-stage img {
  position: absolute;
  top: 50%;
  left: 50%;
  max-width: none;
  pointer-events: none;
}
.nx-cropper-mask {
  position: absolute;
  inset: 0;
  box-shadow: 0 0 0 999px rgba(0, 0, 0, 0.45);
  pointer-events: none;
}
.nx-cropper-grid {
  position: absolute;
  inset: 0;
  border: 1px solid rgba(255, 255, 255, 0.85);
  border-radius: 50%;
  background-image: linear-gradient(rgba(255, 255, 255, 0.45) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.45) 1px, transparent 1px);
  background-size: 33.33% 33.33%;
  pointer-events: none;
}
.nx-cropper-zoom {
  display: flex;
  align-items: center;
  gap: 12px;
  color: var(--nx-ink-2);
  font-size: 13px;
}
.nx-cropper-zoom :deep(.ant-slider) {
  flex: 1;
}
.nx-cropper-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
</style>
