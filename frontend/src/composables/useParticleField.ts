import { onBeforeUnmount, onMounted, type Ref } from 'vue'

/**
 * 粒子网络（首页 Hero 背景）—— canvas-nest 算法
 *
 * 实现取自开源库 canvas-nest.js（hustcc，MIT）的公开算法：
 *   - 粒子以恒定速度漂移、碰边反弹（无弹簧、无加速度，因此柔和无抖动）；
 *   - 距离足够近的粒子之间连细线，线宽/透明度随距离衰减；
 *   - 光标作为"枢纽"：对半径内粒子连线，并对处于外环的粒子施加 3%/帧 的
 *     轻柔牵引 —— 鼠标慢移时粒子被聚拢，快移时跟不上而散开。
 * 相比弹簧模型，这套是纯位置积分，观感更"呼吸"、不生硬。
 *
 * 性能（2026-09 修复）：原实现每帧逐粒子/逐连线拼接 rgba 字符串且不限帧率，
 * 在 160fps 下形成分配风暴导致堆持续增长、页面卡死。现改为：
 *   - rAF 限帧（maxFps）；
 *   - 颜色字符串启动时一次性预计算，按 alpha 分桶批量描边，运行时零字符串分配；
 *   - 粒子 arc 合并为单个 path 一次性 fill，连线按桶合并 stroke，减少绘制调用；
 *   - 离屏 / 切后台暂停；DPR 上限 2。
 * 无障碍：prefers-reduced-motion 时只静态绘制一帧。
 */
export interface ParticleFieldOptions {
  /** 每 10000px² 的粒子数 */
  density?: number
  maxParticles?: number
  /** 粒子间连线距离（px） */
  linkDistance?: number
  /** 光标连线 / 牵引半径（px） */
  mouseDistance?: number
  /** 光标牵引强度（每帧向光标靠拢的比例，越小越柔） */
  attraction?: number
  /** 粒子与线条颜色（"r,g,b"） */
  color?: string
  /** 画布整体透明度 */
  opacity?: number
  /** 动画帧率上限（默认 60，背景动画无需跟随高刷屏） */
  maxFps?: number
}

interface Point {
  x: number
  y: number
  xa: number
  ya: number
}

const DEFAULTS: Required<ParticleFieldOptions> = {
  density: 1.0,
  maxParticles: 80,
  linkDistance: 86,
  mouseDistance: 150,
  attraction: 0.03,
  color: '23, 20, 14',
  opacity: 0.5,
  maxFps: 60,
}

/** alpha 分桶数：颜色字符串按桶预计算，运行时零拼接 */
const ALPHA_BUCKETS = 8
/** 粒子半径（px） */
const PARTICLE_RADIUS = 0.9
/** 连线最大线宽 */
const LINK_MAX_WIDTH = 0.8
const TWO_PI = Math.PI * 2

export function useParticleField(
  canvasRef: Ref<HTMLCanvasElement | null>,
  options: ParticleFieldOptions = {},
) {
  const opts: Required<ParticleFieldOptions> = { ...DEFAULTS, ...options }

  const fillStyle = `rgba(${opts.color}, 0.85)`
  const alphaStyles = Array.from(
    { length: ALPHA_BUCKETS },
    (_, i) => `rgba(${opts.color}, ${((i + 1) / ALPHA_BUCKETS).toFixed(3)})`,
  )
  const frameInterval = 1000 / Math.max(opts.maxFps, 1)

  let ctx: CanvasRenderingContext2D | null = null
  let points: Point[] = []
  let raf = 0
  let width = 0
  let height = 0
  let running = false
  let visible = true
  let reduceMotion = false
  let lastFrameTime = 0

  // 分桶线段缓冲（每帧复用，避免反复分配）：[x1,y1,x2,y2, ...]
  const linkBuckets: number[][] = Array.from({ length: ALPHA_BUCKETS }, () => [])
  const mouseBuckets: number[][] = Array.from({ length: ALPHA_BUCKETS }, () => [])

  const mouse: { x: number | null; y: number | null } = { x: null, y: null }
  let resizeObs: ResizeObserver | null = null
  let io: IntersectionObserver | null = null

  function build() {
    const count = Math.max(
      24,
      Math.min(opts.maxParticles, Math.round(((width * height) / 10000) * opts.density)),
    )
    points = Array.from({ length: count }, () => ({
      x: Math.random() * width,
      y: Math.random() * height,
      xa: 2 * Math.random() - 1,
      ya: 2 * Math.random() - 1,
    }))
  }

  function resize() {
    const canvas = canvasRef.value
    if (!canvas) return
    const rect = canvas.getBoundingClientRect()
    width = rect.width
    height = rect.height
    const dpr = Math.min(window.devicePixelRatio || 1, 2)
    canvas.width = Math.round(width * dpr)
    canvas.height = Math.round(height * dpr)
    canvas.style.opacity = String(opts.opacity)
    ctx = canvas.getContext('2d')
    if (ctx) ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
    build()
    if (reduceMotion) step()
  }

  /** 按 alpha 落入分桶索引 */
  function bucketOf(ratio: number) {
    const index = Math.floor(ratio * ALPHA_BUCKETS)
    return index < 0 ? 0 : index >= ALPHA_BUCKETS ? ALPHA_BUCKETS - 1 : index
  }

  /** 清空分桶线段缓冲 */
  function resetBuckets() {
    for (let i = 0; i < ALPHA_BUCKETS; i++) {
      linkBuckets[i].length = 0
      mouseBuckets[i].length = 0
    }
  }

  /** 把分桶线段批量描边 */
  function strokeBuckets(buckets: number[][]) {
    if (!ctx) return
    for (let b = 0; b < ALPHA_BUCKETS; b++) {
      const segments = buckets[b]
      if (!segments.length) continue
      ctx.strokeStyle = alphaStyles[b]
      ctx.lineWidth = ((b + 1) / ALPHA_BUCKETS) * LINK_MAX_WIDTH
      ctx.beginPath()
      for (let k = 0; k < segments.length; k += 4) {
        ctx.moveTo(segments[k], segments[k + 1])
        ctx.lineTo(segments[k + 2], segments[k + 3])
      }
      ctx.stroke()
    }
  }

  function step() {
    if (!ctx) return
    ctx.clearRect(0, 0, width, height)

    const link2 = opts.linkDistance * opts.linkDistance
    const mouse2 = opts.mouseDistance * opts.mouseDistance

    // 漂移 + 碰边反弹（纯位置更新，无绘制）
    for (const p of points) {
      p.x += p.xa
      p.y += p.ya
      if (p.x > width || p.x < 0) p.xa = -p.xa
      if (p.y > height || p.y < 0) p.ya = -p.ya
    }

    resetBuckets()

    // 粒子间连线：按 alpha 分桶收集
    for (let i = 0; i < points.length; i++) {
      const a = points[i]
      for (let j = i + 1; j < points.length; j++) {
        const b = points[j]
        const dx = a.x - b.x
        const dy = a.y - b.y
        const d2 = dx * dx + dy * dy
        if (d2 < link2) {
          const bucket = bucketOf(1 - d2 / link2)
          const segments = linkBuckets[bucket]
          segments.push(a.x, a.y, b.x, b.y)
        }
      }
    }

    // 光标枢纽：连线收集 + 外环轻柔牵引
    if (mouse.x !== null && mouse.y !== null) {
      const mx = mouse.x
      const my = mouse.y
      for (const p of points) {
        const dx = p.x - mx
        const dy = p.y - my
        const d2 = dx * dx + dy * dy
        if (d2 < mouse2) {
          if (d2 >= mouse2 / 2) {
            p.x -= opts.attraction * dx
            p.y -= opts.attraction * dy
          }
          const bucket = bucketOf(1 - d2 / mouse2)
          const segments = mouseBuckets[bucket]
          segments.push(p.x, p.y, mx, my)
        }
      }
    }

    // 粒子点：合并为单 path 一次性填充
    ctx.fillStyle = fillStyle
    ctx.beginPath()
    for (const p of points) {
      ctx.moveTo(p.x + PARTICLE_RADIUS, p.y)
      ctx.arc(p.x, p.y, PARTICLE_RADIUS, 0, TWO_PI)
    }
    ctx.fill()

    // 连线批量描边（零字符串分配）
    strokeBuckets(linkBuckets)
    strokeBuckets(mouseBuckets)
  }

  function loop(now: number) {
    // 限帧：不足一帧间隔则跳过绘制，仍继续排队
    if (now - lastFrameTime >= frameInterval) {
      lastFrameTime = now - ((now - lastFrameTime) % frameInterval)
      step()
    }
    raf = requestAnimationFrame(loop)
  }

  function start() {
    if (running || reduceMotion) return
    running = true
    lastFrameTime = 0
    raf = requestAnimationFrame(loop)
  }

  function stop() {
    running = false
    cancelAnimationFrame(raf)
  }

  function onVisibility() {
    if (document.hidden) stop()
    else if (visible) start()
  }

  function onPointerMove(e: PointerEvent) {
    const canvas = canvasRef.value
    if (!canvas) return
    const rect = canvas.getBoundingClientRect()
    mouse.x = e.clientX - rect.left
    mouse.y = e.clientY - rect.top
  }

  function onPointerLeave() {
    mouse.x = null
    mouse.y = null
  }

  onMounted(() => {
    const canvas = canvasRef.value
    if (!canvas) return
    reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    resize()

    resizeObs = new ResizeObserver(() => resize())
    resizeObs.observe(canvas)

    // 监听宿主容器（canvas 自身 pointer-events:none，事件由父级冒泡）
    const host = canvas.parentElement ?? canvas
    host.addEventListener('pointermove', onPointerMove)
    host.addEventListener('pointerleave', onPointerLeave)

    io = new IntersectionObserver((entries) => {
      visible = entries[0]?.isIntersecting ?? true
      if (visible && !document.hidden) start()
      else stop()
    })
    io.observe(canvas)
    document.addEventListener('visibilitychange', onVisibility)

    if (reduceMotion) step()
    else start()
  })

  onBeforeUnmount(() => {
    stop()
    resizeObs?.disconnect()
    io?.disconnect()
    document.removeEventListener('visibilitychange', onVisibility)
    const canvas = canvasRef.value
    const host = canvas?.parentElement ?? canvas
    host?.removeEventListener('pointermove', onPointerMove)
    host?.removeEventListener('pointerleave', onPointerLeave)
  })
}
