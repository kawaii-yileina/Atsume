<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeftOutlined, LinkOutlined } from '@ant-design/icons-vue'
import AnimePlayer from '../components/work/AnimePlayer.vue'
import { useAuthStore } from '../stores/auth'
import {
  getDanmaku,
  getWorkDetail,
  getWorkProgress,
  saveWorkProgress,
  streamWorkSources,
  type DanmakuComment,
  type WatchProgress,
  type WorkDetail,
  type WorkResource,
  type WorkSource,
  type WorkSourceStreamEvent,
  type WorkUnit,
} from '../api/work'

interface SourcePlayback {
  units: WorkUnit[]
  resources: WorkResource[]
}

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const workUrl = computed(() => String(route.query.url || ''))
const workTitle = computed(() => String(route.query.title || ''))
const workType = computed(() => String(route.query.type || ''))
const detail = ref<WorkDetail | null>(null)
const loading = ref(false)
const error = ref(false)
const selectedEpisode = ref<WorkUnit | null>(null)
const sourceProbing = ref(false)
const episodeResolving = ref(false)
const sourceError = ref('')
const activeSourceUrl = ref('')
const sourcePlayback = new Map<string, SourcePlayback>()
let sourceAbort: AbortController | null = null
const danmakuEnabled = ref(false)
const danmakuMessage = ref('')
const danmakuComments = ref<DanmakuComment[]>([])
const resumeProgress = ref<WatchProgress | null>(null)
const playStartSeconds = ref(0)
const resumeHint = ref('')
let lastSavedAt = 0

const typeLabels: Record<string, string> = {
  novel: '小说',
  comic: '漫画',
  anime: '番剧',
  drama: '连续剧',
}

function labelOf(type?: string): string {
  return typeLabels[type ?? ''] ?? '作品'
}

function formatPosition(seconds: number): string {
  const total = Math.max(0, Math.floor(seconds))
  const h = Math.floor(total / 3600)
  const m = Math.floor((total % 3600) / 60)
  const s = total % 60
  const pad = (n: number) => String(n).padStart(2, '0')
  return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${m}:${pad(s)}`
}

let resumeConsumed = false

async function loadProgress() {
  resumeProgress.value = null
  resumeConsumed = false
  playStartSeconds.value = 0
  resumeHint.value = ''
  await auth.ensureLoaded()
  if (!auth.loginUser || !detail.value) return
  const type = detail.value.summary.contentType
  const key = detail.value.summary.detailUrl || workUrl.value
  if (!type || !key) return
  try {
    resumeProgress.value = await getWorkProgress(type, key)
  } catch {
    resumeProgress.value = null
  }
}

/** 串行落库：避免切集时旧进度晚到覆盖新进度 */
let saveChain: Promise<unknown> = Promise.resolve()

function persistProgress(position: number, duration: number, force = false) {
  if (!auth.loginUser || !detail.value) return
  const unit = selectedEpisode.value
  if (!force && Date.now() - lastSavedAt < 5000) return
  lastSavedAt = Date.now()
  const summary = detail.value.summary
  const payload = {
    contentType: summary.contentType,
    contentKey: summary.detailUrl || workUrl.value,
    title: summary.title,
    coverUrl: summary.coverUrl,
    detailUrl: summary.detailUrl || workUrl.value,
    sourceName: summary.sourceName,
    unitIndex: unit?.index,
    unitTitle: unit?.title,
    unitUrl: unit?.url,
    positionSeconds: Math.max(0, Math.floor(position)),
    durationSeconds: Math.max(0, Math.floor(duration)),
  }
  saveChain = saveChain.then(() => saveWorkProgress(payload)).catch(() => undefined)
  if (resumeProgress.value) {
    resumeProgress.value = { ...resumeProgress.value, ...payload }
  }
}

function onPlayerProgress(payload: { currentTime: number; duration: number }) {
  // 接近结尾时把进度归零，下次从头看
  const atEnd = payload.duration > 0 && payload.currentTime >= payload.duration - 10
  persistProgress(atEnd ? 0 : payload.currentTime, payload.duration)
}

watch(selectedEpisode, (unit) => {
  const resume = resumeProgress.value as WatchProgress | null
  if (!unit) {
    playStartSeconds.value = 0
    return
  }
  const sameUnit = Boolean(
    resume && !resumeConsumed && (
      (resume.unitIndex != null && unit.index === resume.unitIndex)
      || (resume.unitUrl && unit.url === resume.unitUrl)
      || (resume.unitTitle && unit.title === resume.unitTitle)
    ),
  )
  if (resume && sameUnit) {
    const position = resume.positionSeconds || 0
    playStartSeconds.value = position > 1 ? position : 0
    resumeHint.value = position > 1
      ? `已定位到上次观看：${formatPosition(position)}`
      : `已定位到上次观看：${unit.title}`
    resumeConsumed = true
  } else {
    playStartSeconds.value = 0
    resumeHint.value = ''
  }
})

function statusText(status?: string): string {
  if (status === 'ONGOING') return '连载中'
  if (status === 'COMPLETED') return '已完结'
  return ''
}

function canPlay(unit: WorkUnit): boolean {
  const type = detail.value?.summary.contentType
  return (type === 'anime' || type === 'drama')
    && Boolean(unit.url && /^https?:\/\//i.test(unit.url))
    && /\.(mp4|webm|ogg|m3u8)(\?.*)?$/i.test(unit.url ?? '')
}

async function resolveEpisode(unit: WorkUnit): Promise<WorkUnit | null> {
  const current = detail.value
  if (!current || !unit.url || !/^https?:\/\//i.test(unit.url)) return null
  if (episodeResolving.value) return null
  episodeResolving.value = true
  sourceError.value = '正在解析视频源...'
  try {
    const resolved = await getWorkDetail(unit.url, current.summary.title, 'anime')
    const mediaUnit = resolved.units?.find((item) => canPlay(item))
      ?? (resolved.resources?.[0]?.url
        ? {
            type: 'EPISODE',
            index: unit.index,
            title: unit.title,
            url: resolved.resources[0].url,
          }
        : null)
    if (!mediaUnit || !canPlay(mediaUnit)) {
      sourceError.value = '该集暂时没有解析到可播放视频源'
      return null
    }
    // 解析出来的是播放地址，集数和标题仍沿用剧集目录里的，避免进度记成别的集
    const playable: WorkUnit = {
      ...mediaUnit,
      index: unit.index ?? mediaUnit.index,
      title: unit.title || mediaUnit.title,
    }
    selectedEpisode.value = playable
    sourceError.value = ''
    void loadDanmaku()
    return playable
  } catch {
    sourceError.value = '该集暂时无法解析视频源'
    return null
  } finally {
    episodeResolving.value = false
  }
}

function onUnitClick(event: MouseEvent, unit: WorkUnit) {
  resumeConsumed = true
  playStartSeconds.value = 0
  if (canPlay(unit)) {
    event.preventDefault()
    selectedEpisode.value = unit
    void loadDanmaku()
    persistProgress(0, 0, true)
    return
  }
  if (detail.value?.summary.contentType === 'anime' && unit.url) {
    event.preventDefault()
    void resolveEpisode(unit)
    persistProgress(0, 0, true)
    return
  }
  // 小说/漫画章节暂跳源站，仍记录看到哪一章
  selectedEpisode.value = unit
  persistProgress(0, 0, true)
}

/** 上次观看的单元：优先按序号匹配，其次按播放地址、标题兜底（不同来源的序号可能不一致） */
function resumeMatch(units: WorkUnit[]): WorkUnit | undefined {
  const resume = resumeProgress.value as WatchProgress | null
  if (!resume || resumeConsumed) return undefined
  if (resume.unitIndex != null) {
    const byIndex = units.find((unit) => unit.index === resume.unitIndex)
    if (byIndex) return byIndex
  }
  if (resume.unitUrl) {
    const byUrl = units.find((unit) => unit.url && unit.url === resume.unitUrl)
    if (byUrl) return byUrl
  }
  if (resume.unitTitle) {
    return units.find((unit) => unit.title === resume.unitTitle)
  }
  return undefined
}

function preferredResumeIndex(): number | undefined {
  const resume = resumeProgress.value as WatchProgress | null
  return resume && !resumeConsumed ? resume.unitIndex ?? undefined : undefined
}

function chooseEpisode(units: WorkUnit[], preferredIndex?: number): WorkUnit | null {
  const preferred = preferredIndex == null
    ? undefined
    : units.find((unit) => unit.index === preferredIndex && canPlay(unit))
  const matched = resumeMatch(units)
  const matchedPlayable = matched && canPlay(matched) ? matched : undefined
  return preferred ?? matchedPlayable ?? units.find((unit) => canPlay(unit)) ?? null
}

function applySourcePlayback(target: string, preferredIndex?: number) {
  const current = detail.value
  const playback = sourcePlayback.get(target)
  if (!current || !playback) return
  activeSourceUrl.value = target
  current.units = playback.units
  current.resources = playback.resources
  selectedEpisode.value = chooseEpisode(playback.units, preferredIndex)
  if (current.summary.contentType !== 'anime') return
  if (selectedEpisode.value) {
    void loadDanmaku()
    return
  }
  const preferred = preferredIndex == null
    ? undefined
    : playback.units.find((unit) => unit.index === preferredIndex)
  const fallback = preferred ?? resumeMatch(playback.units) ?? playback.units[0]
  if (fallback) {
    void resolveEpisode(fallback)
  }
}

function switchSource(source: WorkSource) {
  const target = source.detailUrl
  if (!target || target === activeSourceUrl.value) return
  if (source.available === false) {
    sourceError.value = '该播放源暂时不可用，请切换其他来源'
    return
  }
  if (!sourcePlayback.has(target)) {
    sourceError.value = '该播放源仍在探测，请稍候'
    return
  }
  sourceError.value = ''
  applySourcePlayback(target, selectedEpisode.value?.index)
}

function handleSourceEvent(event: WorkSourceStreamEvent) {
  const current = detail.value
  if (!current) return
  if (!current.summary.sources) current.summary.sources = []
  let source = current.summary.sources.find((item) => item.detailUrl === event.detailUrl)
  if (!source) {
    source = {
      sourceName: event.sourceName,
      detailUrl: event.detailUrl,
      scriptName: event.scriptName,
      sourceUrl: event.sourceUrl,
    }
    current.summary.sources.push(source)
  }
  source.sourceName = event.sourceName || source.sourceName
  source.scriptName = event.scriptName ?? source.scriptName
  source.sourceUrl = event.sourceUrl ?? source.sourceUrl
  source.available = event.available ?? source.available
  source.latencyMs = event.latencyMs ?? source.latencyMs
  source.probeMessage = event.message ?? source.probeMessage
  if (event.stage === 'DISCOVERED') return
  const playback = {
    units: event.units ?? [],
    resources: event.resources ?? [],
  }
  sourcePlayback.set(event.detailUrl, playback)
  if (event.stage === 'READY' && !activeSourceUrl.value) {
    applySourcePlayback(event.detailUrl, preferredResumeIndex())
    return
  }
  if (activeSourceUrl.value === event.detailUrl) {
    applySourcePlayback(event.detailUrl, selectedEpisode.value?.index ?? preferredResumeIndex())
  }
}

async function loadSources() {
  const current = detail.value
  if (!current || current.summary.contentType !== 'anime' || current.units.length) return
  sourceAbort?.abort()
  const controller = new AbortController()
  sourceAbort = controller
  sourceProbing.value = true
  sourceError.value = ''
  const timeout = window.setTimeout(() => controller.abort(), 90_000)
  try {
    await streamWorkSources(current.summary.title, 'anime', handleSourceEvent, controller.signal)
  } catch (reason) {
    if ((reason as Error)?.name !== 'AbortError') {
      sourceError.value = '播放源探测失败，番剧信息已正常展示'
    }
  } finally {
    window.clearTimeout(timeout)
    if (sourceAbort === controller) sourceAbort = null
    sourceProbing.value = false
  }
}

async function loadDanmaku() {
  danmakuComments.value = []
  danmakuMessage.value = ''
  const current = detail.value
  const episode = selectedEpisode.value
  if (!current || !episode || current.summary.contentType !== 'anime') return
  try {
    const result = await getDanmaku(
      current.summary.title,
      episode.index ?? 1,
      current.animeMeta?.bangumiId,
    )
    danmakuEnabled.value = result.enabled
    danmakuMessage.value = result.message || ''
    danmakuComments.value = result.comments ?? []
  } catch {
    danmakuEnabled.value = false
    danmakuMessage.value = '弹幕加载失败'
  }
}

async function load() {
  if (!workUrl.value) {
    detail.value = null
    error.value = true
    return
  }
  sourceAbort?.abort()
  sourceAbort = null
  loading.value = true
  error.value = false
  selectedEpisode.value = null
  sourceError.value = ''
  activeSourceUrl.value = ''
  resumeProgress.value = null
  resumeConsumed = false
  playStartSeconds.value = 0
  resumeHint.value = ''
  sourcePlayback.clear()
  try {
    const next = await getWorkDetail(workUrl.value, workTitle.value, workType.value)
    if (!next.summary.sources) next.summary.sources = []
    detail.value = next
    await loadProgress()
    const resume = resumeProgress.value as WatchProgress | null
    const preferredUnit = resume ? resume.unitIndex : undefined
    if (next.units.length) {
      sourcePlayback.set(next.summary.detailUrl, {
        units: next.units,
        resources: next.resources,
      })
      applySourcePlayback(next.summary.detailUrl, preferredUnit)
    }
    if (!next.units.length && next.summary.contentType === 'anime') {
      void loadSources()
    }
  } catch {
    detail.value = null
    selectedEpisode.value = null
    error.value = true
  } finally {
    loading.value = false
  }
}

watch(workUrl, load, { immediate: true })
</script>

<template>
  <div class="nx-work-page">
    <div class="nx-work-head">
      <a-button size="small" @click="router.back()">
        <arrow-left-outlined /> 返回
      </a-button>
      <span v-if="detail" class="nx-work-kind">{{ labelOf(detail.summary.contentType) }}</span>
    </div>

    <div v-if="loading" class="nx-work-loading"><a-spin /></div>
    <a-empty v-else-if="error" description="作品详情暂不可用" class="nx-work-empty" />

    <template v-else-if="detail">
      <section class="nx-work-hero">
        <div class="nx-work-cover">
          <img
            v-if="detail.summary.coverUrl"
            :src="detail.summary.coverUrl"
            :alt="detail.summary.title"
            referrerpolicy="no-referrer"
          />
          <span v-else>{{ labelOf(detail.summary.contentType) }}</span>
        </div>
        <div class="nx-work-info">
          <h1>{{ detail.summary.title }}</h1>
          <p v-if="detail.summary.originalTitle" class="nx-work-original">
            {{ detail.summary.originalTitle }}
          </p>
          <p class="nx-work-meta">
            <span v-if="detail.summary.author">作者：{{ detail.summary.author }}</span>
            <span v-if="detail.summary.artist">画师：{{ detail.summary.artist }}</span>
            <span v-if="detail.summary.year">{{ detail.summary.year }}</span>
            <span v-if="detail.summary.region">{{ detail.summary.region }}</span>
            <span v-if="statusText(detail.summary.status)">
              {{ statusText(detail.summary.status) }}
            </span>
          </p>
          <p v-if="detail.summary.latestUnit || detail.summary.totalUnits" class="nx-work-meta">
            <span v-if="detail.summary.latestUnit">最新：{{ detail.summary.latestUnit }}</span>
            <span v-if="detail.summary.totalUnits">共 {{ detail.summary.totalUnits }} 章/集</span>
          </p>
          <p v-if="detail.summary.description" class="nx-work-desc">
            {{ detail.summary.description }}
          </p>
          <div v-if="detail.summary.tags?.length" class="nx-work-tags">
            <span v-for="tag in detail.summary.tags" :key="tag">{{ tag }}</span>
          </div>
          <div v-if="detail.animeMeta" class="nx-anime-meta">
            <div class="nx-anime-rating">
              <strong>{{ detail.animeMeta.score ? detail.animeMeta.score.toFixed(1) : '' }}</strong>
              <span v-if="detail.animeMeta.rank">#{{ detail.animeMeta.rank }}</span>
              <span v-if="detail.animeMeta.votes">{{ detail.animeMeta.votes }} 人评分</span>
            </div>
            <p v-if="detail.animeMeta.summary" class="nx-work-desc">{{ detail.animeMeta.summary }}</p>
            <div v-if="detail.animeMeta.tags?.length" class="nx-work-tags">
              <span v-for="tag in detail.animeMeta.tags.slice(0, 12)" :key="tag">{{ tag }}</span>
            </div>
          </div>
          <div class="nx-work-actions">
            <a
              v-if="detail.summary.sourceUrl"
              :href="detail.summary.sourceUrl"
              target="_blank"
              rel="noopener noreferrer"
              class="nx-work-source-link"
            >
              <link-outlined /> 查看源站
            </a>
            <span class="nx-work-source-name">{{ detail.summary.sourceName }}</span>
          </div>
          <div v-if="(detail.summary.sources?.length ?? 0) > 0" class="nx-work-sources">
            <span class="nx-work-sources-label">播放源</span>
            <button
              v-for="source in detail.summary.sources"
              :key="source.detailUrl"
              type="button"
              class="nx-work-source-chip"
              :class="{
                'is-active': source.detailUrl === activeSourceUrl,
                'is-unavailable': source.available === false,
              }"
              :disabled="source.available === false || !sourcePlayback.has(source.detailUrl)"
              @click="switchSource(source)"
            >
              <span
                class="nx-source-dot"
                :class="{
                  'is-ok': source.available === true,
                  'is-bad': source.available === false,
                }"
              ></span>
              {{ source.sourceName }}
              <small v-if="source.available === true && source.latencyMs">
                {{ source.latencyMs }}ms
              </small>
              <small v-else-if="source.available === false && source.probeMessage">
                {{ source.probeMessage }}
              </small>
              <small v-else-if="sourceProbing">探测中</small>
            </button>
            <span v-if="sourceError" class="nx-source-error">{{ sourceError }}</span>
          </div>
        </div>
      </section>

      <section v-if="selectedEpisode && canPlay(selectedEpisode)" class="nx-work-section nx-work-player">
        <div class="nx-work-section-head">
          <h2>{{ selectedEpisode.title }}</h2>
          <span>{{ labelOf(detail.summary.contentType) }}</span>
        </div>
        <AnimePlayer
          :src="selectedEpisode.url || ''"
          :poster="detail.animeMeta?.coverUrl"
          :danmaku="danmakuComments"
          :start-time="playStartSeconds"
          :enable-anime4k="detail.summary.contentType === 'anime'"
          @progress="onPlayerProgress"
        />
        <p v-if="resumeHint" class="nx-resume-hint">{{ resumeHint }}</p>
        <div class="nx-danmaku-bar">
          <span v-if="danmakuEnabled && danmakuComments.length">
            {{ danmakuComments.length }} 条弹幕
          </span>
          <span v-if="danmakuMessage">{{ danmakuMessage }}</span>
        </div>
      </section>

      <section class="nx-work-section">
        <div class="nx-work-section-head">
          <h2>章节目录 / 剧集</h2>
          <span>{{ detail.units.length }} 项</span>
        </div>
        <div v-if="detail.units.length" class="nx-work-units">
          <a
            v-for="(unit, index) in detail.units"
            :key="`${unit.type || 'UNIT'}-${unit.index ?? index}-${unit.title}`"
            :href="unit.url || undefined"
            :target="unit.url ? '_blank' : undefined"
            :rel="unit.url ? 'noopener noreferrer' : undefined"
            class="nx-work-unit"
            :class="{
              'is-disabled': !unit.url,
              'is-active': selectedEpisode === unit,
            }"
            @click="onUnitClick($event, unit)"
          >
            <span class="nx-work-unit-index">{{ unit.index ?? index + 1 }}</span>
            <span class="nx-work-unit-title">{{ unit.title }}</span>
            <span v-if="unit.publishedAt" class="nx-work-unit-date">{{ unit.publishedAt }}</span>
          </a>
        </div>
        <div v-else-if="sourceProbing" class="nx-work-no-source">
          <p>番剧信息已展示，正在逐个探测播放源...</p>
          <p>每完成一个来源会立即出现在上方，不需要等待全部来源。</p>
          <span v-if="sourceError">{{ sourceError }}</span>
        </div>
        <div v-else-if="detail.summary.contentType === 'anime'" class="nx-work-no-source">
          <p>当前所有可用来源都没有该番剧的视频信息。</p>
          <span v-if="sourceError">{{ sourceError }}</span>
        </div>
        <a-empty v-else description="暂无可展示的章节或剧集" />
      </section>

      <section v-if="detail.animeMeta?.comments?.length" class="nx-work-section">
        <div class="nx-work-section-head">
          <h2>Bangumi 短评</h2>
          <span>{{ detail.animeMeta.comments.length }} 条</span>
        </div>
        <div class="nx-anime-comments">
          <article
            v-for="(comment, index) in detail.animeMeta.comments"
            :key="`${comment.userName}-${index}`"
            class="nx-anime-comment"
          >
            <img v-if="comment.avatarUrl" :src="comment.avatarUrl" :alt="comment.userName" />
            <div>
              <div class="nx-anime-comment-head">
                <strong>{{ comment.userName }}</strong>
                <span v-if="comment.rate">{{ comment.rate }} 星</span>
              </div>
              <p>{{ comment.comment }}</p>
            </div>
          </article>
        </div>
      </section>

      <section v-if="detail.resources.length" class="nx-work-section">
        <div class="nx-work-section-head">
          <h2>资源入口</h2>
        </div>
        <div class="nx-work-resources">
          <a
            v-for="resource in detail.resources"
            :key="resource.url"
            :href="resource.url"
            target="_blank"
            rel="noopener noreferrer"
            class="nx-work-resource"
          >
            {{ resource.kind || '打开' }}
            <span v-if="resource.language">{{ resource.language }}</span>
            <span v-if="resource.official">官方</span>
          </a>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.nx-work-page {
  max-width: 920px;
  margin: 0 auto;
  padding: 24px 16px 64px;
}
.nx-work-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 18px;
}
.nx-work-kind {
  color: var(--nx-ink-2);
  font-size: 12px;
}
.nx-work-loading,
.nx-work-empty {
  display: flex;
  justify-content: center;
  padding: 80px 0;
}
.nx-work-hero {
  display: grid;
  grid-template-columns: 200px minmax(0, 1fr);
  gap: 24px;
  padding: 20px;
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-card);
  background: var(--nx-paper);
}
.nx-work-cover {
  display: flex;
  align-items: center;
  justify-content: center;
  aspect-ratio: 3 / 4;
  overflow: hidden;
  border-radius: var(--nx-radius-card);
  background: linear-gradient(135deg, var(--nx-rule), var(--nx-paper-2));
  color: var(--nx-ink-2);
  font-family: var(--nx-font-display);
  font-size: 22px;
}
.nx-work-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.nx-work-info h1 {
  margin: 0 0 6px;
  font-size: 24px;
  line-height: 1.35;
}
.nx-work-original,
.nx-work-meta,
.nx-work-desc,
.nx-work-source-name {
  color: var(--nx-ink-2);
  font-size: 13px;
  line-height: 1.65;
}
.nx-work-original {
  margin: 0 0 8px;
}
.nx-work-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin: 6px 0;
}
.nx-work-desc {
  margin: 10px 0;
  white-space: pre-wrap;
}
.nx-work-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin: 10px 0;
}
.nx-work-tags span {
  padding: 2px 8px;
  border: 1px solid var(--nx-rule);
  border-radius: 999px;
  color: var(--nx-ink-2);
  font-size: 12px;
}
.nx-work-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 14px;
}
.nx-work-sources {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 12px;
}
.nx-work-sources-label {
  color: var(--nx-ink-2);
  font-size: 12px;
}
.nx-work-source-chip {
  padding: 4px 10px;
  border: 1px solid var(--nx-rule);
  border-radius: 999px;
  background: transparent;
  color: var(--nx-ink);
  font-size: 12px;
  cursor: pointer;
}
.nx-work-source-chip.is-active {
  border-color: var(--nx-accent);
  color: var(--nx-accent);
}
.nx-work-source-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--nx-accent);
  font-size: 13px;
}
.nx-work-section {
  margin-top: 24px;
  padding: 18px 20px;
  border: 1px solid var(--nx-rule);
  border-radius: var(--nx-radius-card);
  background: var(--nx-paper);
}
.nx-work-section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 12px;
}
.nx-work-section-head h2 {
  margin: 0;
  font-size: 16px;
}
.nx-work-section-head span {
  color: var(--nx-ink-2);
  font-size: 12px;
}
.nx-work-units {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 8px;
  max-height: 520px;
  overflow: auto;
}
.nx-work-unit {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 1px solid var(--nx-rule);
  border-radius: 8px;
  color: inherit;
  font-size: 13px;
  text-decoration: none;
}
.nx-work-unit:hover {
  border-color: var(--nx-accent);
}
.nx-work-unit.is-disabled {
  opacity: 0.6;
}
.nx-work-unit-index {
  min-width: 24px;
  color: var(--nx-accent);
  font-variant-numeric: tabular-nums;
}
.nx-work-unit-title {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.nx-work-unit-date {
  color: var(--nx-ink-3);
  font-size: 11px;
}
.nx-work-unit.is-active {
  border-color: var(--nx-accent);
  background: color-mix(in srgb, var(--nx-accent) 8%, transparent);
}
.nx-work-resources {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.nx-work-resource {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border: 1px solid var(--nx-rule);
  border-radius: 999px;
  color: var(--nx-ink);
  font-size: 12px;
}
.nx-anime-meta {
  margin: 12px 0;
  padding: 12px 14px;
  border: 1px solid var(--nx-rule);
  border-radius: 10px;
}
.nx-anime-rating {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 8px;
  color: var(--nx-ink-2);
  font-size: 12px;
}
.nx-anime-rating strong {
  color: var(--nx-accent);
  font-family: var(--nx-font-display);
  font-size: 28px;
}
.nx-source-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--nx-ink-3);
}
.nx-source-dot.is-ok {
  background: #2e9e5b;
}
.nx-source-dot.is-bad {
  background: #c4473a;
}
.nx-work-source-chip small {
  margin-left: 6px;
  color: var(--nx-ink-3);
  font-size: 10px;
}
.nx-work-source-chip.is-unavailable {
  opacity: 0.65;
}
.nx-work-source-chip:disabled {
  cursor: wait;
}
.nx-source-error {
  color: #c4473a;
  font-size: 12px;
}
.nx-danmaku-bar {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-top: 8px;
  color: var(--nx-ink-2);
  font-size: 12px;
}
.nx-resume-hint {
  margin: 8px 0 0;
  color: var(--nx-accent);
  font-size: 12px;
}
.nx-anime-comments {
  display: flex;
  flex-direction: column;
  gap: 12px;
  max-height: 520px;
  overflow: auto;
}
.nx-anime-comment {
  display: grid;
  grid-template-columns: 36px minmax(0, 1fr);
  gap: 10px;
}
.nx-anime-comment img {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  object-fit: cover;
}
.nx-anime-comment-head {
  display: flex;
  gap: 10px;
  align-items: baseline;
  font-size: 13px;
}
.nx-anime-comment-head span {
  color: var(--nx-accent);
  font-size: 12px;
}
.nx-anime-comment p {
  margin: 4px 0 0;
  color: var(--nx-ink-2);
  font-size: 13px;
  line-height: 1.6;
}
@media (max-width: 640px) {
  .nx-work-hero {
    grid-template-columns: 120px minmax(0, 1fr);
    gap: 14px;
    padding: 14px;
  }
  .nx-work-info h1 {
    font-size: 19px;
  }
.nx-work-no-source {
  padding: 24px 16px;
  border: 1px dashed var(--nx-rule);
  border-radius: 8px;
  color: var(--nx-ink-2);
  font-size: 13px;
  line-height: 1.7;
}
.nx-work-no-source p {
  margin: 0;
}
.nx-work-no-source span {
  color: #c4473a;
}
.nx-work-units {
    grid-template-columns: 1fr;
  }
}
</style>
