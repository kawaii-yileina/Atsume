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
 * 性能：canvas 2D + rAF；离屏 / 切后台暂停；DPR 上限 2。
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
}

interface Point {
  x: number
  y: number
  xa: number
  ya: number
}

const DEFAULTS: Required<ParticleFieldOptions> = {
  density: 1.0,
  maxParticles: 120,
  linkDistance: 86,
  mouseDistance: 150,
  attraction: 0.03,
  color: '23, 20, 14',
  opacity: 0.5,
}

export function useParticleField(
  canvasRef: Ref<HTMLCanvasElement | null>,
  options: ParticleFieldOptions = {},
) {
  const opts: Required<ParticleFieldOptions> = { ...DEFAULTS, ...options }

  let ctx: CanvasRenderingContext2D | null = null
  let points: Point[] = []
  let raf = 0
  let width = 0
  let height = 0
  let running = false
  let visible = true
  let reduceMotion = false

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

  function step() {
    if (!ctx) return
    ctx.clearRect(0, 0, width, height)

    const link2 = opts.linkDistance * opts.linkDistance
    const mouse2 = opts.mouseDistance * opts.mouseDistance

    // 漂移 + 碰边反弹 + 画点
    for (const p of points) {
      p.x += p.xa
      p.y += p.ya
      if (p.x > width || p.x < 0) p.xa = -p.xa
      if (p.y > height || p.y < 0) p.ya = -p.ya
      ctx.beginPath()
      ctx.arc(p.x, p.y, 0.9, 0, Math.PI * 2)
      ctx.fillStyle = `rgba(${opts.color}, 0.85)`
      ctx.fill()
    }

    // 粒子间连线：越近越实
    for (let i = 0; i < points.length; i++) {
      const a = points[i]
      for (let j = i + 1; j < points.length; j++) {
        const b = points[j]
        const dx = a.x - b.x
        const dy = a.y - b.y
        const d2 = dx * dx + dy * dy
        if (d2 < link2) {
          const alpha = 1 - d2 / link2
          ctx.strokeStyle = `rgba(${opts.color}, ${alpha})`
          ctx.lineWidth = alpha * 0.8
          ctx.beginPath()
          ctx.moveTo(a.x, a.y)
          ctx.lineTo(b.x, b.y)
          ctx.stroke()
        }
      }
    }

    // 光标枢纽：连线 + 外环轻柔牵引（canvas-nest 同款，仅 d²∈[max/2, max) 时牵引）
    if (mouse.x !== null && mouse.y !== null) {
      for (const p of points) {
        const dx = p.x - mouse.x
        const dy = p.y - mouse.y
        const d2 = dx * dx + dy * dy
        if (d2 < mouse2) {
          if (d2 >= mouse2 / 2) {
            p.x -= opts.attraction * dx
            p.y -= opts.attraction * dy
          }
          const alpha = 1 - d2 / mouse2
          ctx.strokeStyle = `rgba(${opts.color}, ${alpha})`
          ctx.lineWidth = alpha * 0.8
          ctx.beginPath()
          ctx.moveTo(p.x, p.y)
          ctx.lineTo(mouse.x, mouse.y)
          ctx.stroke()
        }
      }
    }
  }

  function loop() {
    step()
    raf = requestAnimationFrame(loop)
  }

  function start() {
    if (running || reduceMotion) return
    running = true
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
