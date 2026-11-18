<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import Artplayer from 'artplayer'
import Hls from 'hls.js'
import artplayerPluginDanmuku, { type Danmu } from 'artplayer-plugin-danmuku'
import artplayerPluginAnime4k from 'artplayer-plugin-anime4k'
import type { DanmakuComment } from '../../api/work'

const props = defineProps<{
  src: string
  poster?: string
  danmaku?: DanmakuComment[]
  /** 续播位置（秒），只在挂载后跳一次 */
  startTime?: number
  /** 是否启用 Anime4K 超分（仅番剧） */
  enableAnime4k?: boolean
}>()

const emit = defineEmits<{
  progress: [payload: { currentTime: number; duration: number }]
}>()

type Anime4kMode = 'auto' | 'off' | 'performance' | 'balanced' | 'quality'

const ANIME4K_MODE_KEY = 'nexus.anime4k.mode'

const container = ref<HTMLDivElement | null>(null)
let player: Artplayer | null = null
let danmakuPlugin: { load: (items: Danmu[]) => Promise<unknown> } | null = null
let lastEmit = 0

function savedAnime4kMode(): Anime4kMode {
  const raw = localStorage.getItem(ANIME4K_MODE_KEY)
  const modes: Anime4kMode[] = ['auto', 'off', 'performance', 'balanced', 'quality']
  return raw && (modes as string[]).includes(raw) ? (raw as Anime4kMode) : 'auto'
}

function onTimeUpdate() {
  if (!player) return
  const now = Date.now()
  // 1 秒一次，父组件再做节流落库
  if (now - lastEmit < 1000) return
  lastEmit = now
  const currentTime = player.currentTime || 0
  const duration = player.duration || 0
  if (Number.isFinite(currentTime)) {
    emit('progress', { currentTime, duration: Number.isFinite(duration) ? duration : 0 })
  }
}

function toDanmaku(items: DanmakuComment[]): Danmu[] {
  return items.map((item) => ({
    text: item.content,
    time: item.time,
    mode: item.mode === 4 ? 2 : item.mode === 5 ? 1 : 0,
    color: `#${(item.color & 0xffffff).toString(16).padStart(6, '0')}`,
  }))
}

function anime4kPlugin() {
  return artplayerPluginAnime4k({
    mode: savedAnime4kMode(),
    labels: {
      setting: 'Anime4K 超分',
      auto: '自动',
      off: '关闭',
      performance: '流畅',
      balanced: '均衡',
      quality: '画质',
      autoActive: '自动（{mode}）',
      unsupported: '当前环境不支持',
      struggling: '当前显卡带不动该档位，已提示；可换更轻的档位',
    },
    onModeChange: (mode: Anime4kMode) => {
      localStorage.setItem(ANIME4K_MODE_KEY, mode)
    },
  })
}

function mountPlayer() {
  if (!container.value || !props.src) return
  destroyPlayer()
  const plugins = []
  if (props.enableAnime4k) {
    plugins.push(anime4kPlugin())
  }
  plugins.push(
    artplayerPluginDanmuku({
      danmuku: toDanmaku(props.danmaku ?? []),
      speed: 5,
      opacity: 0.92,
      fontSize: 25,
      margin: [5, 5],
      antiOverlap: true,
      synchronousPlayback: true,
    }) as never,
  )
  player = new Artplayer({
    container: container.value,
    url: props.src,
    poster: props.poster ?? '',
    autoplay: false,
    muted: false,
    volume: 0.8,
    pip: true,
    fullscreen: true,
    fullscreenWeb: true,
    setting: true,
    playbackRate: true,
    aspectRatio: true,
    miniProgressBar: true,
    customType: {
      m3u8(video: HTMLVideoElement, url: string, art: Artplayer) {
        if (Hls.isSupported()) {
          const hls = new Hls()
          hls.loadSource(url)
          hls.attachMedia(video)
          hls.on(Hls.Events.MANIFEST_PARSED, () => {
            if (art.option.autoplay) void art.play()
          })
          ;(art as unknown as { hls?: Hls }).hls = hls
        } else {
          video.src = url
        }
      },
    },
    plugins,
  })
  danmakuPlugin = (player as unknown as {
    plugins: { artplayerPluginDanmuku?: typeof danmakuPlugin }
  }).plugins.artplayerPluginDanmuku ?? null
  player.on('video:timeupdate', onTimeUpdate)
  player.on('video:ended', () => {
    if (player) emit('progress', { currentTime: player.currentTime || 0, duration: player.duration || 0 })
  })
  const resumeAt = props.startTime ?? 0
  if (resumeAt > 1) {
    let attempts = 0
    const detach = () => {
      player?.off('video:loadedmetadata', seekToResume)
      player?.off('video:canplay', seekToResume)
    }
    const seekToResume = () => {
      if (!player) return
      if (Math.abs((player.currentTime || 0) - resumeAt) < 1.5) {
        detach()
        return
      }
      if (attempts >= 3) {
        detach()
        return
      }
      attempts++
      try {
        player.currentTime = resumeAt
      } catch {
        // 元数据未就绪时忽略，等 canplay 再试
      }
    }
    // HLS 场景下 loadedmetadata 可能早于分片就绪，canplay 再兜几次
    player.on('video:loadedmetadata', seekToResume)
    player.on('video:canplay', seekToResume)
  }
}

function destroyPlayer() {
  const current = player as unknown as { hls?: Hls } | null
  if (current?.hls) {
    current.hls.destroy()
  }
  if (player) {
    if (player.currentTime > 0) {
      emit('progress', { currentTime: player.currentTime, duration: player.duration || 0 })
    }
    player.destroy(false)
    player = null
  }
  danmakuPlugin = null
}

watch(
  () => props.src,
  () => mountPlayer(),
)

watch(
  () => props.enableAnime4k,
  () => mountPlayer(),
)

watch(
  () => props.danmaku,
  (items) => {
    if (danmakuPlugin && items) {
      void danmakuPlugin.load(toDanmaku(items))
    }
  },
  { deep: true },
)

onMounted(mountPlayer)
onBeforeUnmount(destroyPlayer)
</script>

<template>
  <div ref="container" class="nx-artplayer"></div>
</template>

<style scoped>
.nx-artplayer {
  width: 100%;
  aspect-ratio: 16 / 9;
  background: #000;
}
</style>
