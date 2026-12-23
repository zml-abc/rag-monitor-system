<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import WbIcon from '@/components/workbench/WbIcon.vue'

interface Beam {
  rot: number
  w: number
  opacity: number
  blur: number
  tint: string
  duration: number
  delay: number
  sway: number
  shift: number
}

interface Mote {
  x: number
  y: number
  size: number
  vx: number
  vy: number
  phase: number
  twinkle: number
  alpha: number
  color: string
  dust: boolean
}

interface Ripple {
  x: number
  y: number
  age: number
  life: number
  radius: number
  strength: number
  squash: number
  tint?: string
}

interface Meteor {
  id: number
  left: number
  top: number
  dx: number
  dy: number
  length: number
  duration: number
  angle: number
}

interface QuoteChar {
  ch: string
  index: number
  punct: boolean
}

interface DustParticle {
  x: number
  y: number
  size: number
  delay: number
  life: number
  dx: number
  dy: number
  sway: number
  freq: number
  phase: number
}

interface DustBucket {
  color: string
  particles: DustParticle[]
}

type ViewTransitionDocument = Document & {
  startViewTransition?: (callback: () => Promise<void> | void) => { finished: Promise<void> }
}

const TAU = Math.PI * 2
const COLORS = ['186, 240, 243', '255, 236, 202', '146, 207, 246']
const QUOTE_PUNCT = /^[，。；、]$/

/** 从右上方“光源”散开的光柱：角度、宽度、亮度、模糊、冷暖色各不相同。 */
const beams: Beam[] = [
  { rot: -32, w: 70, opacity: 0.28, blur: 18, tint: '255, 244, 208', duration: 27, delay: -9, sway: 2.2, shift: 18 },
  { rot: -23, w: 34, opacity: 0.5, blur: 8, tint: '255, 250, 228', duration: 23, delay: -15, sway: 1.9, shift: 12 },
  { rot: -14, w: 110, opacity: 0.3, blur: 22, tint: '255, 238, 198', duration: 31, delay: -4, sway: 1.6, shift: 22 },
  { rot: -5, w: 26, opacity: 0.68, blur: 6, tint: '255, 250, 230', duration: 24, delay: -11, sway: 2.2, shift: 10 },
  { rot: 5, w: 64, opacity: 0.4, blur: 12, tint: '255, 246, 216', duration: 29, delay: -19, sway: 1.8, shift: 18 },
  { rot: 14, w: 100, opacity: 0.34, blur: 18, tint: '255, 236, 194', duration: 33, delay: -6, sway: 1.5, shift: 20 },
  { rot: 24, w: 42, opacity: 0.38, blur: 10, tint: '255, 244, 210', duration: 26, delay: -13, sway: 2.1, shift: 12 },
]

const beamVars = beams.map((beam) => ({
  '--rot': `${beam.rot}deg`,
  '--w': `${beam.w}px`,
  '--half': `${beam.w / 2}px`,
  '--o': `${beam.opacity}`,
  '--blur': `${beam.blur}px`,
  '--tint': beam.tint,
  '--dur': `${beam.duration}s`,
  '--delay': `${beam.delay}s`,
  '--sway': `${beam.sway}deg`,
  '--shift': `${beam.shift}px`,
}))

const chips = ['自动表单生成', 'AI 自动回复监测', '本地部署']
const chipDemos = ['form', 'reply', 'local']

/** 人民日报金句轮播：每句按语义断成两行，长度不同时按最长行自动缩小字号。 */
const QUOTES: string[][] = [
  ['追风赶月莫停留，', '平芜尽处是春山。'],
  ['夜色难免黑凉，', '前行必有曙光。'],
  ['路虽远，行则将至；', '事虽难，做则必成。'],
  ['星光不问赶路人，', '时光不负有心人。'],
  ['山不让尘，', '川不辞盈。'],
  ['心有所信，', '方能行远。'],
  ['向下扎根，', '向上生长。'],
  ['等风来，', '不如追风去。'],
  ['日日行不怕千万里，', '常常做不怕千万事。'],
  ['追光的人，', '终会光芒万丈。'],
  ['没有比脚更长的路，', '没有比人更高的山。'],
  ['最慢的步伐不是跬步，而是徘徊；', '最快的脚步不是冲刺，而是坚持。'],
  ['平凡铸就伟大，', '英雄来自人民。'],
  ['只争朝夕，', '不负韶华。'],
]
const QUOTE_INTERVAL = 6500
const QUOTE_CHAR_MS = 820
const QUOTE_BASE_DELAY_MS = 560
const QUOTE_LEAVE_MS = 520
const QUOTE_LEAVE_STAGGER_MS = 14
/* 离场时长按最长的一句算：旧句可能比新句长，不能拿新句的长度提前把它掐掉。 */
const QUOTE_MAX_CHARS = Math.max(...QUOTES.map((lines) => lines.join('').length))
const quoteLeaveMs = QUOTE_LEAVE_MS + Math.max(0, QUOTE_MAX_CHARS - 1) * QUOTE_LEAVE_STAGGER_MS + 80
const ENTER_MS = 960
const FRAME_CYCLE_SECONDS = 19

const router = useRouter()
const stageRef = ref<HTMLElement | null>(null)
const causticRef = ref<HTMLCanvasElement | null>(null)
const flowRef = ref<HTMLCanvasElement | null>(null)
const dustCanvasRef = ref<HTMLCanvasElement | null>(null)
const enterButtonRef = ref<HTMLButtonElement | null>(null)
const entering = ref(false)
const dusting = ref(false)
const quoteIndex = ref(Math.floor(Math.random() * QUOTES.length))
const currentQuote = computed(() => QUOTES[quoteIndex.value] ?? QUOTES[0])
const hasSwapped = ref(false)
const fitFromScale = ref(1)
const meteor = ref<Meteor | null>(null)

function quoteScaleOf(lines: string[]): number {
  const longest = Math.max(...lines.map((line) => line.length))
  return Math.min(1, 9 / Math.max(1, longest))
}

const quoteScale = computed(() => quoteScaleOf(currentQuote.value))
const quoteRows = computed<QuoteChar[][]>(() => {
  let index = 0
  return currentQuote.value.map((line) =>
    Array.from(line).map((ch) => ({ ch, index: index++, punct: QUOTE_PUNCT.test(ch) })),
  )
})
const quoteLength = computed(() => quoteRows.value.reduce((total, row) => total + row.length, 0))
const quoteStaggerMs = computed(() =>
  Math.round(Math.max(18, Math.min(40, 620 / Math.max(1, quoteLength.value)))),
)
const quoteEnterMs = computed(() => 80 + Math.max(0, quoteLength.value - 1) * quoteStaggerMs.value + QUOTE_CHAR_MS)
const meteorStyle = computed<Record<string, string>>(() => {
  const m = meteor.value
  if (!m) return {}
  const style: Record<string, string> = {
    left: `${m.left}vw`,
    top: `${m.top}vh`,
    width: `${m.length}px`,
    rotate: `${m.angle}deg`,
    '--meteor-dx': `${m.dx}vmin`,
    '--meteor-dy': `${m.dy}vmin`,
    animationDuration: `${m.duration}ms`,
  }
  return style
})

let stageEl: HTMLElement | null = null
let rafId = 0
let exitTimer = 0
let quoteTimer = 0
let punctTimers: number[] = []
let meteorScheduleTimer = 0
let meteorCleanupTimer = 0
let meteorSeq = 0
let quoteHovered = false
let navigationRequested = false
let dustCtx: CanvasRenderingContext2D | null = null
let dustBuckets: DustBucket[] = []
let dustActive = false
let dustClock = 0
let dustDpr = 1
let dustW = 0
let dustH = 0
let dustReady = false
let dustReadyQuote = -1
let dustReadyW = 0
let dustReadyH = 0
let dustPrepToken = 0
let dustPrepTimer = 0
let clock = 0
let lastTs = 0
let lastCausticTs = 0
let reduceMotion = false
let isVisible = true
let targetX = 0
let targetY = 0
let parallaxX = 0
let parallaxY = 0
let pointerWind = 0
let pointerWindTarget = 0
let windDrift = 0
let lastPointerX = 0
let lastPointerAt = 0
let hasPointerSample = false
let nextGustAt = 0
let gustStart = 0
let gustEnd = 0
let gustDir = 1
let gustStrength = 0

let causticMode: 'webgl' | '2d' | 'none' = 'none'
let causticGl: WebGLRenderingContext | null = null
let causticProgram: WebGLProgram | null = null
let causticTimeLoc: WebGLUniformLocation | null = null
let causticCtx: CanvasRenderingContext2D | null = null
let causticImage: ImageData | null = null
let causticW = 0
let causticH = 0

let flowCtx: CanvasRenderingContext2D | null = null
let flowW = 0
let flowH = 0
let motes: Mote[] = []
let ripples: Ripple[] = []
let nextRippleAt = 3.2

function rand(lo: number, hi: number): number {
  return lo + Math.random() * (hi - lo)
}

function clamp(value: number, lo: number, hi: number): number {
  return Math.min(hi, Math.max(lo, value))
}

/* ---------- 进入工作台：涟漪 → 湖光回拢 → 泛白交接；随时可打断 ---------- */

function originOf(event: Event | undefined): { x: number; y: number } {
  const target = event?.currentTarget
  const el = target instanceof HTMLElement ? target : enterButtonRef.value
  const rect = el?.getBoundingClientRect()
  if (!rect || !rect.width || !rect.height) {
    return { x: window.innerWidth * 0.13, y: window.innerHeight * 0.77 }
  }
  return { x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 }
}

function enter(event?: Event): void {
  /* 入场动画、转场动画播放中都可以再次触发：第二次点击直接放行。 */
  if (entering.value) {
    skipEnter()
    return
  }
  const hasDust = canEnterAsDust()
  cancelDustPrep()
  entering.value = true
  window.clearInterval(quoteTimer)
  quoteTimer = 0
  clearPunctuationTimers()
  cancelMeteor()
  if (reduceMotion) {
    goWorkbench()
    return
  }
  /* 标题已经安静下来、粒子的「字模」也准备好了：文案先化成沙，再被风带走。 */
  if (hasDust) startDustDissolve()
  const origin = originOf(event)
  spawnRipple(
    origin.x / Math.max(1, window.innerWidth),
    origin.y / Math.max(1, window.innerHeight),
    { life: 2.3, radius: 0.24, strength: 0.38, squash: 0.42, tint: '216, 245, 242' },
  )
  exitTimer = window.setTimeout(goWorkbench, ENTER_MS)
}

function skipEnter(): void {
  if (navigationRequested) return
  window.clearTimeout(exitTimer)
  /* 二次点击是「我现在就要进」：不再等共享元素快照，直接走。 */
  goWorkbench(true)
}

function goWorkbench(instant = false): void {
  if (navigationRequested) return
  navigationRequested = true
  const navigate = () => router.push('/workbench')
  const doc = document as ViewTransitionDocument
  if (!instant && !reduceMotion && typeof doc.startViewTransition === 'function') {
    try {
      const transition = doc.startViewTransition(async () => {
        await navigate()
      })
      void transition.finished.catch(() => {})
      return
    } catch {
      // 浏览器不支持或上下文不满足时退回普通跳转
    }
  }
  void navigate()
}

function onKeydown(event: KeyboardEvent): void {
  if (event.key !== 'Enter' || event.repeat) return
  const target = event.target as HTMLElement | null
  if (target && (target.tagName === 'BUTTON' || target.tagName === 'A')) return
  event.preventDefault()
  enter()
}

/* ---------- 人民日报金句随机轮播：光读过新句，风吹散旧句 ---------- */

function nextQuote(): void {
  if (reduceMotion || entering.value || QUOTES.length < 2) return
  let next = quoteIndex.value
  for (let attempt = 0; attempt < 6 && next === quoteIndex.value; attempt += 1) {
    next = Math.floor(Math.random() * QUOTES.length)
  }
  if (next === quoteIndex.value) next = (next + 1) % QUOTES.length

  const nextLines = QUOTES[next] ?? QUOTES[0]
  fitFromScale.value = quoteScale.value / quoteScaleOf(nextLines)
  hasSwapped.value = true
  quoteIndex.value = next
  void nextTick(() => schedulePunctuationRipples())
  /* 新句一入 DOM 就开始备新的粒子字模：克隆里动画被停掉，所以快照是读完后的样子；
     这样字模的失效窗口只有几百毫秒，不会让用户等完整个逐字动画才点得到粒子效果。 */
  scheduleDustSnapshot(90)
}

function startQuoteCarousel(): void {
  window.clearInterval(quoteTimer)
  quoteTimer = 0
  if (reduceMotion || quoteHovered || entering.value || document.hidden) return
  quoteTimer = window.setInterval(nextQuote, QUOTE_INTERVAL)
}

function pauseQuotes(): void {
  quoteHovered = true
  window.clearInterval(quoteTimer)
  quoteTimer = 0
}

function resumeQuotes(): void {
  if (!quoteHovered) return
  quoteHovered = false
  startQuoteCarousel()
}

function clearPunctuationTimers(): void {
  for (const id of punctTimers) window.clearTimeout(id)
  punctTimers = []
}

/** 光带读到逗号、句号时，在字符正下方落一圈涟漪。 */
function schedulePunctuationRipples(): void {
  clearPunctuationTimers()
  if (reduceMotion || entering.value) return
  const baseDelay = hasSwapped.value ? 0 : QUOTE_BASE_DELAY_MS
  const kickoff = window.setTimeout(() => {
    punctTimers = punctTimers.filter((id) => id !== kickoff)
    if (reduceMotion || entering.value) return
    const nodes = stageRef.value?.querySelectorAll<HTMLElement>(
      `.splash-quote[data-quote="${quoteIndex.value}"] .quote-char.is-punct`,
    )
    if (!nodes?.length) return
    nodes.forEach((node) => {
      const index = Number(node.dataset.ci ?? 0)
      const isFullStop = node.textContent === '。'
      const delay = baseDelay + index * quoteStaggerMs.value + 250
      const timer = window.setTimeout(() => {
        punctTimers = punctTimers.filter((id) => id !== timer)
        if (reduceMotion || entering.value) return
        const rect = node.getBoundingClientRect()
        if (!rect.width || !rect.height) return
        spawnRipple(
          (rect.left + rect.width / 2) / Math.max(1, window.innerWidth),
          (rect.top + rect.bottom) / 2 / Math.max(1, window.innerHeight),
          {
            life: isFullStop ? 6.4 : 5.2,
            radius: isFullStop ? 0.075 : 0.052,
            strength: isFullStop ? 0.46 : 0.32,
            squash: isFullStop ? 0.42 : 0.5,
            tint: '255, 244, 214',
          },
        )
      }, delay)
      punctTimers.push(timer)
    })
  }, 30)
  punctTimers.push(kickoff)
}

/* ---------- 只在开屏出现一次的流星 ---------- */

function cancelMeteor(): void {
  if (meteorScheduleTimer) window.clearTimeout(meteorScheduleTimer)
  if (meteorCleanupTimer) window.clearTimeout(meteorCleanupTimer)
  meteorScheduleTimer = 0
  meteorCleanupTimer = 0
  meteor.value = null
}

function fireMeteor(): void {
  if (reduceMotion || entering.value) return
  if (document.hidden) {
    meteorScheduleTimer = window.setTimeout(fireMeteor, 1800)
    return
  }
  meteorSeq += 1
  const dx = rand(26, 36)
  const dy = rand(11, 16)
  const duration = rand(1050, 1400)
  meteor.value = {
    id: meteorSeq,
    left: rand(42, 58),
    top: rand(2, 10),
    dx,
    dy,
    length: rand(110, 180),
    duration,
    angle: (Math.atan2(dy, dx) * 180) / Math.PI,
  }
  meteorCleanupTimer = window.setTimeout(() => {
    meteor.value = null
  }, duration + 120)
}

function scheduleMeteor(): void {
  if (reduceMotion) return
  meteorScheduleTimer = window.setTimeout(fireMeteor, rand(3000, 6000))
}

/* ---------- 点击进入：把当前 hero 文案化成粒子，被风带走 ----------
 * 浏览器不能直接读 DOM 的像素，所以把 .splash-main 克隆进 SVG foreignObject 里
 * 栅格化一遍，再从这张「字模」上采样出粒子。字模在标题读完、画面安静时预先准备好，
 * 点击时只剩下几千个点的运动；太早点（字模还没备好）或浏览器不支持时沿用原来的上浮淡出。 */

function canEnterAsDust(): boolean {
  return (
    dustReady &&
    !reduceMotion &&
    dustReadyQuote === quoteIndex.value &&
    dustReadyW === window.innerWidth &&
    dustReadyH === window.innerHeight
  )
}

function cancelDustPrep(): void {
  if (dustPrepTimer) window.clearTimeout(dustPrepTimer)
  dustPrepTimer = 0
  dustPrepToken += 1
  dustReady = false
  dustReadyQuote = -1
}

function scheduleDustSnapshot(delay = 0): void {
  if (reduceMotion) return
  if (dustPrepTimer) window.clearTimeout(dustPrepTimer)
  dustPrepTimer = 0
  dustPrepToken += 1
  dustReady = false
  dustReadyQuote = -1
  dustPrepTimer = window.setTimeout(() => {
    dustPrepTimer = 0
    void prepareDustSnapshot()
  }, Math.max(0, delay))
}

function buildDustSnapshotUrl(
  source: HTMLElement,
  w: number,
  h: number,
): { url: string; title: DOMRect; hero: DOMRect } | null {
  if (!stageEl) return null
  const titleEl = source.querySelector<HTMLElement>('.splash-title')
  const heroEl = source.querySelector<HTMLElement>('.splash-hero')
  if (!titleEl || !heroEl) return null
  const title = titleEl.getBoundingClientRect()
  const hero = heroEl.getBoundingClientRect()

  const clone = source.cloneNode(true) as HTMLElement
  clone.querySelectorAll('.quote-swap-leave-active').forEach((node) => node.remove())
  clone.style.setProperty('--px', '0')
  clone.style.setProperty('--py', '0')
  clone.style.setProperty('--splash-serif', getComputedStyle(stageEl).getPropertyValue('--splash-serif'))

  const hashes = new Set<string>()
  for (const el of [source, ...source.querySelectorAll('*')]) {
    for (const attr of el.attributes) {
      if (attr.name.startsWith('data-v-')) hashes.add(attr.name)
    }
  }
  let css = ''
  for (const sheet of document.styleSheets) {
    let rules: CSSRuleList | null = null
    try {
      rules = sheet.cssRules
    } catch {
      continue
    }
    if (!rules) continue
    for (const rule of rules) {
      const text = rule.cssText
      for (const hash of hashes) {
        if (text.includes(hash)) {
          css += text + '\n'
          break
        }
      }
    }
  }
  if (!css) return null
  css +=
    '\n.splash-main, .splash-main *, .splash-main *::before, .splash-main *::after { animation: none !important; transition: none !important; }\n'

  const holder = document.createElement('div')
  holder.setAttribute('xmlns', 'http://www.w3.org/1999/xhtml')
  holder.setAttribute('style', `position:relative;width:${w}px;height:${h}px;overflow:hidden;`)
  holder.appendChild(clone)
  const foreign = document.createElementNS('http://www.w3.org/2000/svg', 'foreignObject')
  foreign.setAttribute('x', '0')
  foreign.setAttribute('y', '0')
  foreign.setAttribute('width', String(w))
  foreign.setAttribute('height', String(h))
  foreign.appendChild(holder)
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg')
  svg.setAttribute('xmlns', 'http://www.w3.org/2000/svg')
  svg.setAttribute('width', String(w))
  svg.setAttribute('height', String(h))
  const styleEl = document.createElementNS('http://www.w3.org/2000/svg', 'style')
  styleEl.textContent = css
  svg.appendChild(styleEl)
  svg.appendChild(foreign)
  const markup = new XMLSerializer().serializeToString(svg)
  return { url: `data:image/svg+xml;charset=utf-8,${encodeURIComponent(markup)}`, title, hero }
}

async function prepareDustSnapshot(): Promise<void> {
  if (reduceMotion || entering.value || !stageEl) return
  const source = stageEl.querySelector<HTMLElement>('.splash-main')
  if (!source) return
  const token = dustPrepToken
  const quote = quoteIndex.value
  const w = window.innerWidth
  const h = window.innerHeight
  let snapshot: { url: string; title: DOMRect; hero: DOMRect } | null = null
  try {
    snapshot = buildDustSnapshotUrl(source, w, h)
  } catch {
    snapshot = null
  }
  if (!snapshot) return
  if (token !== dustPrepToken || quote !== quoteIndex.value || entering.value) return

  let data: Uint8ClampedArray
  try {
    const img = new Image()
    img.src = snapshot.url
    await img.decode()
    if (token !== dustPrepToken || quote !== quoteIndex.value || entering.value) return
    const canvas = document.createElement('canvas')
    canvas.width = w
    canvas.height = h
    const ctx = canvas.getContext('2d', { willReadFrequently: true })
    if (!ctx) return
    ctx.drawImage(img, 0, 0, w, h)
    data = ctx.getImageData(0, 0, w, h).data
  } catch {
    /* 某些浏览器不允许把带 foreignObject 的 SVG 画进 canvas：静默退回原转场。 */
    return
  }
  if (token !== dustPrepToken || quote !== quoteIndex.value || entering.value) return

  const { title, hero } = snapshot
  const density = Math.max(0.75, Math.sqrt((w * h) / (1440 * 900)))
  const titleStep = Math.max(2, Math.round(2 * density))
  const restStep = Math.max(3, Math.round(4 * density))
  const travelScale = Math.max(0.7, Math.min(1.25, w / 1440))
  const buckets = new Map<string, DustParticle[]>()

  const addSample = (sx: number, sy: number, step: number): void => {
    const x = Math.floor(sx)
    const y = Math.floor(sy)
    if (x < 0 || y < 0 || x >= w || y >= h) return
    const i = (y * w + x) * 4
    const alpha = data[i + 3]
    if (alpha < 90) return
    const r = data[i]
    const g = data[i + 1]
    const b = data[i + 2]
    /* 去掉偏白的高光/半透明胶囊底色，只留下真正像「字」的墨色、金色和青色。 */
    if (r > 236 && g > 236 && b > 232) return
    const color = `rgb(${r & 0xe0}, ${g & 0xe0}, ${b & 0xe0})`
    const sweep = clamp((sx - hero.left) / Math.max(1, hero.width), 0, 1)
    const vertical = clamp((sy - hero.top) / Math.max(1, hero.height), 0, 1)
    const particle: DustParticle = {
      x: sx + (Math.random() - 0.5) * step * 0.55,
      y: sy + (Math.random() - 0.5) * step * 0.55,
      size: step * (0.82 + Math.random() * 0.28),
      /* 风从左边先到：越靠右的字越晚被吹散，像一行字被风从左往右「吃掉」。 */
      delay: 0.015 + sweep * 0.24 + vertical * 0.03 + Math.random() * 0.045,
      life: 0.62 + Math.random() * 0.55,
      dx: (190 + Math.random() * 290) * travelScale,
      dy: -(16 + Math.random() * 120) * travelScale,
      sway: (4 + Math.random() * 16) * travelScale,
      freq: 6 + Math.random() * 7,
      phase: Math.random() * TAU,
    }
    const list = buckets.get(color)
    if (list) list.push(particle)
    else buckets.set(color, [particle])
  }

  /* 标题：用更密的采样保留字的轮廓；其余小字和按钮：稍疏一点，只留一层沙。 */
  const titlePad = 12
  const tx0 = Math.max(0, Math.floor(title.left - titlePad))
  const ty0 = Math.max(0, Math.floor(title.top - titlePad))
  const tx1 = Math.min(w - 1, Math.ceil(title.right + titlePad))
  const ty1 = Math.min(h - 1, Math.ceil(title.bottom + titlePad))
  for (let y = ty0; y <= ty1; y += titleStep) {
    for (let x = tx0; x <= tx1; x += titleStep) {
      addSample(x + (Math.random() - 0.5) * titleStep, y + (Math.random() - 0.5) * titleStep, titleStep)
    }
  }
  const hx0 = Math.max(0, Math.floor(hero.left - 10))
  const hy0 = Math.max(0, Math.floor(hero.top - 10))
  const hx1 = Math.min(w - 1, Math.ceil(hero.right + 10))
  const hy1 = Math.min(h - 1, Math.ceil(hero.bottom + 10))
  for (let y = hy0; y <= hy1; y += restStep) {
    for (let x = hx0; x <= hx1; x += restStep) {
      if (x >= tx0 && x <= tx1 && y >= ty0 && y <= ty1) continue
      addSample(x + (Math.random() - 0.5) * restStep, y + (Math.random() - 0.5) * restStep, restStep)
    }
  }
  if (!buckets.size) return

  dustBuckets = [...buckets].map(([color, particles]) => ({ color, particles }))
  dustReady = true
  dustReadyQuote = quote
  dustReadyW = w
  dustReadyH = h
}

function resizeDust(): void {
  const canvas = dustCanvasRef.value
  if (!canvas) return
  dustDpr = Math.min(window.devicePixelRatio || 1, 2)
  dustW = window.innerWidth
  dustH = window.innerHeight
  const pw = Math.max(1, Math.round(dustW * dustDpr))
  const ph = Math.max(1, Math.round(dustH * dustDpr))
  if (canvas.width !== pw || canvas.height !== ph) {
    canvas.width = pw
    canvas.height = ph
  }
  dustCtx?.setTransform(dustDpr, 0, 0, dustDpr, 0, 0)
}

function setupDust(): void {
  const canvas = dustCanvasRef.value
  if (!canvas) return
  dustCtx = canvas.getContext('2d')
  resizeDust()
}

function startDustDissolve(): boolean {
  if (!dustCtx || !dustBuckets.length) return false
  dustClock = 0
  dustActive = true
  dusting.value = true
  paintDust()
  return true
}

function paintDust(): void {
  const ctx = dustCtx
  if (!ctx) return
  ctx.clearRect(0, 0, dustW, dustH)
  let alive = false
  for (const bucket of dustBuckets) {
    ctx.fillStyle = bucket.color
    ctx.beginPath()
    for (const p of bucket.particles) {
      const age = dustClock - p.delay
      if (age >= p.life) continue
      alive = true
      let px = p.x
      let py = p.y
      let size = p.size
      if (age > 0) {
        const u = age / p.life
        const blow = Math.pow(u, 1.55)
        const wave = u * p.freq + p.phase
        px = p.x + p.dx * blow + Math.sin(wave) * p.sway * u
        py = p.y + p.dy * blow + Math.cos(wave * 0.85) * p.sway * 0.65 * u
        size = p.size * (1 - Math.pow(u, 2.1))
      }
      if (size > 0.2) ctx.rect(px, py, size, size)
    }
    ctx.fill()
  }
  if (!alive) {
    dustActive = false
    ctx.clearRect(0, 0, dustW, dustH)
  }
}

function stepDust(dt: number): void {
  if (!dustActive) return
  dustClock += dt
  paintDust()
}

/* ---------- 焦散水光网：WebGL 程序化水焦散，无 WebGL 时退回低分辨率 2D ---------- */

const CAUSTIC_VERTEX = [
  'attribute vec2 aPos;',
  'varying vec2 vUv;',
  'void main() {',
  '  vUv = aPos * 0.5 + 0.5;',
  '  gl_Position = vec4(aPos, 0.0, 1.0);',
  '}',
].join('\n')

const CAUSTIC_FRAGMENT = [
  'precision highp float;',
  'varying vec2 vUv;',
  'uniform float uTime;',
  'void main() {',
  '  vec2 p = mod(vUv * 6.28318530718, 6.28318530718) - 250.0;',
  '  vec2 i = p;',
  '  float c = 1.0;',
  '  float inten = 0.005;',
  '  for (int n = 0; n < 5; n++) {',
  '    float t = uTime * (1.0 - (3.5 / float(n + 1)));',
  '    i = p + vec2(cos(t - i.x) + sin(t + i.y), sin(t - i.y) + cos(t + i.x));',
  '    c += 1.0 / length(vec2(p.x / (sin(i.x + t) / inten), p.y / (cos(i.y + t) / inten)));',
  '  }',
  '  c /= 5.0;',
  '  c = 1.17 - pow(c, 1.4);',
  '  float col = clamp(pow(abs(c), 8.0), 0.0, 1.0);',
  '  float warm = smoothstep(0.35, 0.95, vUv.x) * smoothstep(0.35, 0.95, vUv.y);',
  '  vec3 tint = mix(vec3(0.58, 0.86, 0.93), vec3(1.0, 0.86, 0.66), warm * 0.75);',
  '  gl_FragColor = vec4(tint, col * 0.82);',
  '}',
].join('\n')

function compileCausticShader(gl: WebGLRenderingContext, type: number, source: string): WebGLShader | null {
  const shader = gl.createShader(type)
  if (!shader) return null
  gl.shaderSource(shader, source)
  gl.compileShader(shader)
  if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
    gl.deleteShader(shader)
    return null
  }
  return shader
}

function setupCaustics(): void {
  const canvas = causticRef.value
  if (!canvas) return
  const gl = canvas.getContext('webgl', {
    alpha: true,
    premultipliedAlpha: false,
    antialias: false,
    depth: false,
    stencil: false,
    powerPreference: 'low-power',
  }) as WebGLRenderingContext | null
  if (gl) {
    const vertex = compileCausticShader(gl, gl.VERTEX_SHADER, CAUSTIC_VERTEX)
    const fragment = compileCausticShader(gl, gl.FRAGMENT_SHADER, CAUSTIC_FRAGMENT)
    const program = vertex && fragment ? gl.createProgram() : null
    if (program && vertex && fragment) {
      gl.attachShader(program, vertex)
      gl.attachShader(program, fragment)
      gl.linkProgram(program)
    }
    if (program && vertex && fragment && gl.getProgramParameter(program, gl.LINK_STATUS)) {
      gl.deleteShader(vertex)
      gl.deleteShader(fragment)
      const buffer = gl.createBuffer()
      gl.bindBuffer(gl.ARRAY_BUFFER, buffer)
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, -1, 1, 1, -1, 1, 1]), gl.STATIC_DRAW)
      gl.useProgram(program)
      const posLoc = gl.getAttribLocation(program, 'aPos')
      gl.enableVertexAttribArray(posLoc)
      gl.vertexAttribPointer(posLoc, 2, gl.FLOAT, false, 0, 0)
      gl.disable(gl.DEPTH_TEST)
      gl.disable(gl.BLEND)
      gl.clearColor(0, 0, 0, 0)
      causticGl = gl
      causticProgram = program
      causticTimeLoc = gl.getUniformLocation(program, 'uTime')
      causticMode = 'webgl'
      resizeCaustics()
      return
    }
    if (vertex) gl.deleteShader(vertex)
    if (fragment) gl.deleteShader(fragment)
    if (program) gl.deleteProgram(program)
  }
  /* 不能拿到 WebGL 画面上下文时，走低分辨率 2D 退路。 */
  causticMode = '2d'
  resizeCaustics()
}

function resizeCaustics(): void {
  const canvas = causticRef.value
  if (!canvas) return
  const cw = canvas.clientWidth || window.innerWidth
  const ch = canvas.clientHeight || window.innerHeight
  if (causticMode === 'webgl' && causticGl) {
    const dpr = Math.min(window.devicePixelRatio || 1, 1.5)
    const w = Math.max(2, Math.round(cw * dpr))
    const h = Math.max(2, Math.round(ch * dpr))
    if (canvas.width !== w || canvas.height !== h) {
      canvas.width = w
      canvas.height = h
    }
    causticGl.viewport(0, 0, w, h)
    return
  }
  if (causticMode !== '2d') return
  const w = Math.round(clamp(cw / 11, 92, 176))
  const h = Math.max(56, Math.round((w * ch) / Math.max(1, cw)))
  if (canvas.width !== w || canvas.height !== h || !causticImage) {
    canvas.width = w
    canvas.height = h
    causticW = w
    causticH = h
    causticCtx = canvas.getContext('2d')
    causticImage = causticCtx ? causticCtx.createImageData(w, h) : null
  }
}

function drawCaustics(t: number): void {
  const uTime = 23 + t * 0.42
  if (causticMode === 'webgl' && causticGl && causticProgram && causticTimeLoc) {
    const gl = causticGl
    gl.useProgram(causticProgram)
    gl.uniform1f(causticTimeLoc, uTime)
    gl.drawArrays(gl.TRIANGLES, 0, 6)
    return
  }
  const ctx = causticCtx
  const image = causticImage
  if (!ctx || !image) return
  const data = image.data
  const w = causticW
  const h = causticH
  let i = 0
  for (let y = 0; y < h; y += 1) {
    const v = y / Math.max(1, h - 1)
    const py = v * TAU - 250
    for (let x = 0; x < w; x += 1) {
      const u = x / Math.max(1, w - 1)
      const px = u * TAU - 250
      let ix = px
      let iy = py
      let c = 1
      for (let n = 0; n < 5; n += 1) {
        const tt = uTime * (1 - 3.5 / (n + 1))
        const nix = px + Math.cos(tt - ix) + Math.sin(tt + iy)
        const niy = py + Math.sin(tt - iy) + Math.cos(tt + ix)
        ix = nix
        iy = niy
        const dx = px / (Math.sin(ix + tt) / 0.005)
        const dy = py / (Math.cos(iy + tt) / 0.005)
        c += 1 / Math.sqrt(dx * dx + dy * dy)
      }
      c /= 5
      c = 1.17 - Math.pow(c, 1.4)
      const col = clamp(Math.pow(Math.abs(c), 8), 0, 1)
      const warm = smooth01((u - 0.35) / 0.6) * smooth01((v - 0.35) / 0.6)
      data[i++] = Math.round(255 * (0.58 + 0.42 * warm * 0.75))
      data[i++] = Math.round(255 * (0.86 + 0.0 * warm * 0.75))
      data[i++] = Math.round(255 * (0.93 - 0.27 * warm * 0.75))
      data[i++] = Math.round(col * 0.82 * 255)
    }
  }
  ctx.putImageData(image, 0, 0)
}

function smooth01(value: number): number {
  const x = clamp(value, 0, 1)
  return x * x * (3 - 2 * x)
}

/* ---------- 浮尘光斑 + 同心水波纹（全分辨率画布） ---------- */

function seedMotes(): void {
  motes = []
  for (let i = 0; i < 24; i += 1) {
    motes.push({
      x: Math.random(),
      y: Math.random(),
      size: rand(0.012, 0.058),
      vx: rand(-0.0045, 0.0045),
      vy: rand(-0.0032, 0.0024),
      phase: rand(0, TAU),
      twinkle: rand(0.16, 0.46),
      alpha: rand(0.05, 0.155),
      color: COLORS[Math.floor(Math.random() * COLORS.length)],
      dust: false,
    })
  }
  for (let i = 0; i < 30; i += 1) {
    motes.push({
      x: Math.random(),
      y: Math.random(),
      size: rand(0.0011, 0.0034),
      vx: rand(-0.011, 0.011),
      vy: rand(-0.008, 0.004),
      phase: rand(0, TAU),
      twinkle: rand(0.4, 1.3),
      alpha: rand(0.24, 0.62),
      color: COLORS[Math.floor(Math.random() * COLORS.length)],
      dust: true,
    })
  }
}

function seedRipples(): void {
  ripples = []
  for (let i = 0; i < 4; i += 1) {
    const life = rand(11, 17)
    ripples.push({
      x: rand(0.04, 0.96),
      y: rand(0.55, 1.03),
      age: life * rand(0.04, 0.62),
      life,
      radius: rand(0.18, 0.44),
      strength: rand(0.12, 0.24),
      squash: rand(0.26, 0.4),
    })
  }
  nextRippleAt = 1.8
}

function spawnRipple(
  x: number,
  y: number,
  options: { life?: number; radius?: number; strength?: number; squash?: number; tint?: string } = {},
): void {
  ripples.push({
    x,
    y,
    age: 0,
    life: options.life ?? rand(8, 12),
    radius: options.radius ?? rand(0.12, 0.26),
    strength: options.strength ?? rand(0.18, 0.32),
    squash: options.squash ?? rand(0.25, 0.38),
    tint: options.tint,
  })
  if (ripples.length > 20) ripples.splice(0, ripples.length - 20)
}

function resizeFlow(): void {
  const canvas = flowRef.value
  if (!canvas) return
  const w = canvas.clientWidth || window.innerWidth
  const h = canvas.clientHeight || window.innerHeight
  const dpr = Math.min(window.devicePixelRatio || 1, 1.5)
  const pw = Math.max(1, Math.round(w * dpr))
  const ph = Math.max(1, Math.round(h * dpr))
  if (canvas.width !== pw || canvas.height !== ph) {
    canvas.width = pw
    canvas.height = ph
  }
  flowW = w
  flowH = h
  flowCtx = canvas.getContext('2d')
  if (flowCtx) flowCtx.setTransform(dpr, 0, 0, dpr, 0, 0)
}

function advanceFlow(dt: number): void {
  if (clock > nextRippleAt) {
    spawnRipple(rand(0.04, 0.96), rand(0.56, 1.04), {
      life: rand(11, 17),
      radius: rand(0.16, 0.42),
      strength: rand(0.11, 0.24),
      squash: rand(0.26, 0.4),
    })
    nextRippleAt = clock + rand(2.8, 5.2)
  }
  for (const ripple of ripples) ripple.age += dt
  ripples = ripples.filter((ripple) => ripple.age < ripple.life)
}

function drawFlow(t: number): void {
  const ctx = flowCtx
  if (!ctx) return
  const w = flowW
  const h = flowH
  if (!w || !h) return
  const span = Math.min(w, h)
  ctx.clearRect(0, 0, w, h)
  ctx.globalCompositeOperation = 'lighter'

  /* 水波纹：压扁的同心椭圆，靠近画面下方更有水面透视感 */
  for (const ripple of ripples) {
    const p = clamp(ripple.age / ripple.life, 0, 1)
    if (p <= 0 || p >= 1) continue
    const cx = ripple.x * w
    const cy = ripple.y * h
    const maxR = ripple.radius * Math.max(w, h * 1.35)
    const appear = Math.min(1, p * 10)
    for (let ring = 0; ring < 3; ring += 1) {
      const q = clamp((p - ring * 0.055) / (1 - ring * 0.055), 0, 1)
      if (q <= 0) continue
      const radius = 6 + (1 - Math.pow(1 - q, 2.1)) * maxR * (1 - ring * 0.2)
      const alpha = ripple.strength * appear * Math.pow(1 - q, 2.2) * (1 - ring * 0.22)
      if (alpha <= 0.002) continue
      ctx.strokeStyle = `rgba(${ripple.tint ?? '176, 235, 239'}, ${alpha.toFixed(3)})`
      ctx.lineWidth = Math.max(0.55, 1.5 - q)
      ctx.beginPath()
      ctx.ellipse(cx, cy, radius, radius * ripple.squash, 0, 0, TAU)
      ctx.stroke()
    }
  }

  /* 丁达尔光斑：大而虚的呼吸光团 + 细小的浮尘亮点 */
  for (const mote of motes) {
    let nx = mote.x + t * mote.vx + windDrift * (mote.dust ? 1 : 0.55)
    let ny = mote.y + t * mote.vy
    nx -= Math.floor(nx)
    ny -= Math.floor(ny)
    const px = nx * w
    const py = ny * h
    const edge = Math.min(1, nx * 14, (1 - nx) * 14, ny * 14, (1 - ny) * 14)
    const breathe = 0.62 + 0.38 * Math.sin(t * mote.twinkle + mote.phase)
    const alpha = mote.alpha * edge * breathe
    if (alpha <= 0.003) continue
    const radius = Math.max(0.6, mote.size * span * (1 + 0.12 * Math.sin(t * 0.37 + mote.phase)))
    if (mote.dust) {
      ctx.fillStyle = `rgba(${mote.color}, ${alpha.toFixed(3)})`
      ctx.beginPath()
      ctx.arc(px, py, radius, 0, TAU)
      ctx.fill()
    } else {
      const gradient = ctx.createRadialGradient(px, py, 0, px, py, radius)
      gradient.addColorStop(0, `rgba(${mote.color}, ${(alpha * 0.95).toFixed(3)})`)
      gradient.addColorStop(0.35, `rgba(${mote.color}, ${(alpha * 0.52).toFixed(3)})`)
      gradient.addColorStop(1, `rgba(${mote.color}, 0)`)
      ctx.fillStyle = gradient
      ctx.beginPath()
      ctx.arc(px, py, radius, 0, TAU)
      ctx.fill()
    }
  }
  ctx.globalCompositeOperation = 'source-over'
}

/* ---------- 视差、呼吸与主循环 ---------- */

function onPointerMove(event: PointerEvent): void {
  targetX = clamp((event.clientX / Math.max(1, window.innerWidth) - 0.5) * 2, -1, 1)
  targetY = clamp((event.clientY / Math.max(1, window.innerHeight) - 0.5) * 2, -1, 1)
  if (reduceMotion || entering.value) return
  /* 鼠标移动的速度（而不是位置）变成风：横扫时起风，停下后自己衰减。 */
  const at = performance.now()
  if (hasPointerSample) {
    const elapsed = (at - lastPointerAt) / 1000
    if (elapsed > 0.004 && elapsed < 0.16) {
      const velocity = (event.clientX - lastPointerX) / elapsed
      pointerWindTarget = clamp(velocity / 1700, -1, 1)
    }
  }
  lastPointerX = event.clientX
  lastPointerAt = at
  hasPointerSample = true
}

function onPointerLeave(): void {
  targetX = 0
  targetY = 0
  pointerWindTarget = 0
  hasPointerSample = false
}

function onPointerDown(event: PointerEvent): void {
  if (reduceMotion || entering.value) return
  if (event.pointerType === 'mouse' && event.button !== 0) return
  /* 两个进入按钮的涟漪由 enter() 自己在按钮中心生成，避免点一下出两圈。 */
  const target = event.target instanceof Element ? event.target : null
  if (target?.closest('.splash-enter, .splash-skip')) return
  spawnRipple(
    clamp(event.clientX / Math.max(1, window.innerWidth), 0.02, 0.98),
    clamp(event.clientY / Math.max(1, window.innerHeight), 0.2, 1.02),
  )
}

function onVisibilityChange(): void {
  isVisible = document.visibilityState === 'visible'
  if (!isVisible) {
    if (rafId) cancelAnimationFrame(rafId)
    rafId = 0
    window.clearInterval(quoteTimer)
    quoteTimer = 0
  } else if (!reduceMotion) {
    startLoop()
    startQuoteCarousel()
  }
}

function updateWind(dt: number): void {
  pointerWind += (pointerWindTarget - pointerWind) * Math.min(1, dt * 6.5)
  pointerWindTarget *= Math.exp(-dt * 3)

  if (gustEnd && clock >= gustEnd) gustEnd = 0
  if (!gustEnd) {
    if (!nextGustAt) nextGustAt = clock + rand(7, 11)
    if (clock >= nextGustAt) {
      gustStart = clock
      gustEnd = clock + rand(2.8, 4)
      gustDir = -gustDir
      gustStrength = rand(0.55, 0.9)
      nextGustAt = gustEnd + rand(12, 19)
    }
  }
  let autoWind = 0
  if (gustEnd && clock < gustEnd) {
    const progress = clamp((clock - gustStart) / Math.max(0.001, gustEnd - gustStart), 0, 1)
    autoWind = Math.pow(Math.sin(Math.PI * progress), 2) * gustStrength * gustDir
  }
  const wind = clamp(pointerWind + autoWind, -1.25, 1.25)
  windDrift += wind * dt * 0.034
  stageEl?.style.setProperty('--wind', wind.toFixed(3))
}

function frame(ts: number): void {
  rafId = 0
  if (!isVisible) return
  if (!lastTs) lastTs = ts
  const dt = Math.min(0.05, Math.max(0.001, (ts - lastTs) / 1000))
  lastTs = ts
  clock += dt

  parallaxX += (targetX - parallaxX) * Math.min(1, dt * 2.2)
  parallaxY += (targetY - parallaxY) * Math.min(1, dt * 2.2)
  if (stageEl) {
    stageEl.style.setProperty('--px', parallaxX.toFixed(3))
    stageEl.style.setProperty('--py', parallaxY.toFixed(3))
  }
  updateWind(dt)

  /* WebGL 焦散每帧刷新；2D 退路很慢，用 ~11fps 重绘，省电也足够顺滑 */
  if (causticMode === 'webgl') {
    drawCaustics(clock)
  } else if (!lastCausticTs || ts - lastCausticTs > 90) {
    drawCaustics(clock)
    lastCausticTs = ts
  }
  advanceFlow(dt)
  drawFlow(clock)
  stepDust(dt)
  rafId = requestAnimationFrame(frame)
}

function startLoop(): void {
  if (rafId || !isVisible || reduceMotion) return
  lastTs = 0
  rafId = requestAnimationFrame(frame)
}

function renderStill(): void {
  drawCaustics(2.6)
  drawFlow(2.6)
}

/** 光沿视口内缘走完一圈的周期是 19s；按页脚在底边的实际位置，把它的高光对准流光经过的那一刻。 */
function syncFooterGlow(): void {
  if (!stageEl) return
  const local = stageEl.querySelector<HTMLElement>('.splash-local')
  if (!local) return
  const inset = Math.min(16, Math.max(8, window.innerWidth * 0.009))
  const w = Math.max(1, window.innerWidth - inset * 2)
  const h = Math.max(1, window.innerHeight - inset * 2)
  const rect = local.getBoundingClientRect()
  const x = clamp(rect.left + rect.width / 2 - inset, 0, w)
  /* 路径从左上角出发，顺时针经过上边、右边、底边；这里取底边上页脚中心的进度。 */
  const progress = (w + h + (w - x)) / (2 * (w + h))
  const delay = clamp((progress - 0.5) * FRAME_CYCLE_SECONDS, 0, FRAME_CYCLE_SECONDS)
  stageEl.style.setProperty('--glow-delay', `${delay.toFixed(2)}s`)
}

function handleResize(): void {
  resizeCaustics()
  resizeFlow()
  resizeDust()
  syncFooterGlow()
  if (!entering.value) scheduleDustSnapshot(220)
  if (reduceMotion) renderStill()
}

onMounted(() => {
  stageEl = stageRef.value
  reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  seedMotes()
  seedRipples()
  setupCaustics()
  resizeFlow()
  setupDust()
  syncFooterGlow()
  startQuoteCarousel()
  scheduleMeteor()
  scheduleDustSnapshot(90)
  void nextTick(() => schedulePunctuationRipples())
  window.addEventListener('resize', handleResize)
  window.addEventListener('keydown', onKeydown)
  window.addEventListener('pointermove', onPointerMove, { passive: true })
  stageEl?.addEventListener('pointerleave', onPointerLeave)
  stageEl?.addEventListener('pointerdown', onPointerDown, { passive: true })
  document.addEventListener('visibilitychange', onVisibilityChange)
  if (reduceMotion) {
    renderStill()
  } else {
    drawCaustics(0)
    drawFlow(0)
    startLoop()
  }
})

onBeforeUnmount(() => {
  window.clearTimeout(exitTimer)
  window.clearInterval(quoteTimer)
  clearPunctuationTimers()
  cancelMeteor()
  if (dustPrepTimer) window.clearTimeout(dustPrepTimer)
  dustPrepTimer = 0
  dustPrepToken += 1
  dustActive = false
  dustBuckets = []
  dustCtx = null
  window.removeEventListener('resize', handleResize)
  window.removeEventListener('keydown', onKeydown)
  window.removeEventListener('pointermove', onPointerMove)
  stageEl?.removeEventListener('pointerleave', onPointerLeave)
  stageEl?.removeEventListener('pointerdown', onPointerDown)
  document.removeEventListener('visibilitychange', onVisibilityChange)
  if (rafId) cancelAnimationFrame(rafId)
  rafId = 0
  causticCtx = null
  causticImage = null
  if (causticGl) {
    causticGl.getExtension('WEBGL_lose_context')?.loseContext()
  }
  causticGl = null
  causticProgram = null
  causticTimeLoc = null
  causticMode = 'none'
  flowCtx = null
})
</script>

<template>
  <div
    ref="stageRef"
    class="splash"
    :class="{ 'is-entering': entering, 'is-dusting': dusting }"
    :aria-busy="entering"
  >
    <!-- 背景层：单张晨光湖景（唯一一套，不做深浅切换）+ 丁达尔光束 + 焦散光网 + 水波光斑 -->
    <div class="splash-base" aria-hidden="true"></div>
    <div class="splash-sun" aria-hidden="true"></div>
    <div class="splash-rays" aria-hidden="true">
      <i
        v-for="(style, index) in beamVars"
        :key="index"
        class="beam"
        :style="style"
      ></i>
    </div>
    <canvas ref="causticRef" class="splash-caustics" aria-hidden="true"></canvas>
    <canvas ref="flowRef" class="splash-flow" aria-hidden="true"></canvas>
    <div class="splash-fore" aria-hidden="true">
      <span class="fore-orb fore-orb-a"></span>
      <span class="fore-orb fore-orb-b"></span>
    </div>
    <span v-if="meteor" :key="meteor.id" class="splash-meteor" :style="meteorStyle" aria-hidden="true"></span>
    <div class="splash-vignette" aria-hidden="true"></div>
    <div class="splash-grain" aria-hidden="true"></div>
    <svg class="splash-frame" aria-hidden="true" focusable="false">
      <rect class="frame-base" x="0" y="0" width="100%" height="100%" rx="26" ry="26" />
      <rect class="frame-trail" x="0" y="0" width="100%" height="100%" rx="26" ry="26" pathLength="1000" />
    </svg>

    <header class="splash-top">
      <div class="splash-brand">
        <span class="splash-brand-mark"><WbIcon name="brand" :size="19" /></span>
        <span class="splash-brand-text">
          <span class="splash-brand-title">工作台</span>
          <span class="splash-brand-sub">WORKBENCH</span>
        </span>
      </div>
      <button type="button" class="splash-skip" @click="enter">
        <span>直接进入工作台</span>
        <span class="splash-skip-ico"><WbIcon name="arrow" :size="13" /></span>
      </button>
    </header>

    <main class="splash-main">
      <div
        class="splash-hero"
        @pointerenter="pauseQuotes"
        @pointerleave="resumeQuotes"
        @focusin="pauseQuotes"
        @focusout="resumeQuotes"
      >
        <div class="splash-eyebrow">WORKBENCH · LOCAL INTELLIGENCE</div>
        <h1 class="splash-title">
          <Transition name="quote-swap" :duration="{ enter: quoteEnterMs, leave: quoteLeaveMs }">
            <span
              :key="quoteIndex"
              class="splash-quote"
              :data-quote="quoteIndex"
              :style="{
                '--quote-scale': quoteScale,
                '--char-stagger': `${quoteStaggerMs}ms`,
                '--char-dur': `${QUOTE_CHAR_MS}ms`,
                '--quote-delay': hasSwapped ? '0ms' : `${QUOTE_BASE_DELAY_MS}ms`,
                '--fit-from': fitFromScale,
              }"
            >
              <span v-for="(row, rowIndex) in quoteRows" :key="rowIndex" class="quote-line">
                <span
                  v-for="cell in row"
                  :key="cell.index"
                  class="quote-char"
                  :class="{ 'is-punct': cell.punct }"
                  :data-ci="cell.index"
                  :style="{ '--ci': cell.index }"
                >{{ cell.ch }}</span>
              </span>
            </span>
          </Transition>
        </h1>
        <p class="splash-lede">
          自动表单生成、AI 自动回复监测与知识条目维护，<br />集中在一个本地工作台。资料不出本机，结果随时可用。
        </p>
        <ul class="splash-chips" aria-label="核心功能">
          <li
            v-for="(chip, index) in chips"
            :key="chip"
            :class="`is-${chipDemos[index]}`"
            tabindex="0"
          >
            <span class="chip-demo" aria-hidden="true">
              <i v-for="bar in index === 1 ? 3 : 0" :key="bar"></i>
            </span>
            <span>{{ chip }}</span>
          </li>
        </ul>
        <div class="splash-cta-row">
          <button ref="enterButtonRef" type="button" class="splash-enter" @click="enter">
            <span>{{ entering && !dusting ? '正在进入…' : '进入工作台' }}</span>
            <span class="splash-enter-ico"><WbIcon name="arrow" :size="18" :weight="1.6" /></span>
          </button>
          <span class="splash-note">无需登录，点击直接进入<br />资料只保存在本机</span>
        </div>
      </div>
    </main>

    <canvas ref="dustCanvasRef" class="splash-dust" aria-hidden="true"></canvas>

    <footer class="splash-foot">
      <span class="splash-local">本地部署 · 数据不出本机</span>
      <span>PROJECT RAG / WORKBENCH</span>
    </footer>

    <div class="splash-horizon" aria-hidden="true"></div>
    <div class="splash-bloom" aria-hidden="true"></div>
  </div>
</template>

<style scoped>
.splash {
  --px: 0;
  --py: 0;
  --wind: 0;
  --frame-cycle: 19s;
  --glow-delay: 0s;
  --splash-serif: "Songti SC", "STSong", "Noto Serif SC", "Source Han Serif SC", "SimSun", Georgia, serif;
  position: relative;
  width: 100%;
  height: 100vh;
  height: 100dvh;
  overflow: hidden;
  isolation: isolate;
  background: #e9f2f0;
  color: #0e3341;
  font-family: var(--font-ui, "Microsoft YaHei UI", "Microsoft YaHei", "PingFang SC", "Segoe UI", sans-serif);
  -webkit-font-smoothing: antialiased;
  user-select: none;
}

/* ---------- 背景：单张晨光湖景图（只有这一套，不做深浅切换） ---------- */

.splash-base {
  position: absolute;
  inset: -4%;
  z-index: 0;
  background-image: url("../assets/welcome-bg.jpg");
  background-size: cover;
  background-position: center 50%;
  background-repeat: no-repeat;
  transform-origin: 75% 24%;
  animation: base-breathe 30s ease-in-out infinite alternate;
  will-change: transform;
}

@keyframes base-breathe {
  from {
    transform: translate3d(0, 0, 0) scale(1.015);
  }
  to {
    transform: translate3d(-0.5vw, -0.2vh, 0) scale(1.055);
  }
}

/* ---------- 光源与丁达尔光束 ---------- */

.splash-sun {
  position: absolute;
  z-index: 1;
  top: 22%;
  left: 75%;
  width: 46vw;
  height: 46vw;
  max-width: 780px;
  max-height: 780px;
  border-radius: 50%;
  transform: translate(-50%, -50%);
  background: radial-gradient(
    circle at 50% 50%,
    rgba(255, 253, 232, 0.72) 0%,
    rgba(255, 247, 208, 0.34) 16%,
    rgba(255, 240, 186, 0.14) 36%,
    rgba(255, 238, 178, 0) 62%
  );
  mix-blend-mode: screen;
  filter: blur(14px);
  animation: sun-breathe 11s ease-in-out infinite alternate;
  translate: calc(var(--wind) * 8px) 0;
  will-change: transform, opacity;
  pointer-events: none;
}

@keyframes sun-breathe {
  from {
    transform: translate(-50%, -50%) translate3d(calc(var(--px) * 5px), calc(var(--py) * 4px), 0) scale(0.94);
    opacity: 0.7;
  }
  to {
    transform: translate(-50%, -50%) translate3d(calc(var(--px) * 5px), calc(var(--py) * 4px), 0) scale(1.08);
    opacity: 1;
  }
}

.splash-rays {
  --ray-x: 75%;
  position: absolute;
  inset: 0;
  z-index: 2;
  mix-blend-mode: screen;
  transform: translate3d(calc(var(--px) * 15px), calc(var(--py) * 10px), 0);
  -webkit-mask-image: linear-gradient(180deg, rgba(0, 0, 0, 0) 0%, rgba(0, 0, 0, 0.16) 8%, rgba(0, 0, 0, 0.78) 20%, #000 28%, rgba(0, 0, 0, 0.5) 62%, rgba(0, 0, 0, 0.12) 86%, transparent 100%);
  mask-image: linear-gradient(180deg, rgba(0, 0, 0, 0) 0%, rgba(0, 0, 0, 0.16) 8%, rgba(0, 0, 0, 0.78) 20%, #000 28%, rgba(0, 0, 0, 0.5) 62%, rgba(0, 0, 0, 0.12) 86%, transparent 100%);
  animation: rays-in 2.8s cubic-bezier(0.22, 0.61, 0.36, 1) 0.12s both;
  pointer-events: none;
}

@keyframes rays-in {
  from {
    opacity: 0;
    transform: translate3d(calc(var(--px) * 15px), calc(var(--py) * 10px + 3vh), 0) scaleY(0.86);
  }
  to {
    opacity: 1;
    transform: translate3d(calc(var(--px) * 15px), calc(var(--py) * 10px), 0) scaleY(1);
  }
}

.beam {
  position: absolute;
  top: 10vh;
  left: calc(var(--ray-x) - var(--half));
  width: var(--w);
  height: 150vh;
  transform-origin: 50% 0;
  transform: rotate(var(--rot));
  background: linear-gradient(
    90deg,
    rgba(var(--tint), 0) 0%,
    rgba(var(--tint), 0.35) 26%,
    rgba(var(--tint), 0.9) 50%,
    rgba(var(--tint), 0.35) 74%,
    rgba(var(--tint), 0) 100%
  );
  filter: blur(var(--blur));
  opacity: var(--o);
  animation: beam-sway var(--dur) ease-in-out var(--delay) infinite alternate;
  translate: calc(var(--wind) * 24px) 0;
  rotate: calc(var(--wind) * 1.4deg);
  will-change: transform, opacity, translate, rotate;
}

@keyframes beam-sway {
  0% {
    opacity: calc(var(--o) * 0.45);
    transform: rotate(calc(var(--rot) - var(--sway))) translateX(calc(var(--shift) * -1));
  }
  48% {
    opacity: var(--o);
  }
  100% {
    opacity: calc(var(--o) * 0.74);
    transform: rotate(calc(var(--rot) + var(--sway))) translateX(var(--shift));
  }
}

/* ---------- 焦散光网 / 水波光斑 ---------- */

.splash-caustics {
  position: absolute;
  inset: -18px;
  z-index: 2;
  width: calc(100% + 36px);
  height: calc(100% + 36px);
  mix-blend-mode: screen;
  transform: translate3d(calc(var(--px) * 7px), calc(var(--py) * 5px), 0);
  -webkit-mask-image: radial-gradient(ellipse 62% 54% at 75% 64%, #000 0%, rgba(0, 0, 0, 0.85) 36%, rgba(0, 0, 0, 0.35) 70%, transparent 92%);
  mask-image: radial-gradient(ellipse 62% 54% at 75% 64%, #000 0%, rgba(0, 0, 0, 0.85) 36%, rgba(0, 0, 0, 0.35) 70%, transparent 92%);
  animation: caustics-in 3.2s ease 0.35s both;
  pointer-events: none;
}

@keyframes caustics-in {
  from {
    opacity: 0;
    transform: translate3d(calc(var(--px) * 7px), calc(var(--py) * 5px), 0) scale(0.96);
  }
  to {
    opacity: 0.92;
    transform: translate3d(calc(var(--px) * 7px), calc(var(--py) * 5px), 0) scale(1);
  }
}

.splash-flow {
  position: absolute;
  inset: -18px;
  z-index: 3;
  width: calc(100% + 36px);
  height: calc(100% + 36px);
  mix-blend-mode: screen;
  transform: translate3d(calc(var(--px) * 11px), calc(var(--py) * 8px), 0);
  animation: flow-in 2.8s ease 0.75s both;
  pointer-events: none;
}

/* 文案化成的沙粒：在 hero 的位置原地接管，再被风带向右上方 */
.splash-dust {
  position: absolute;
  inset: 0;
  z-index: 15;
  width: 100%;
  height: 100%;
  pointer-events: none;
}

@keyframes flow-in {
  from {
    opacity: 0;
    transform: translate3d(calc(var(--px) * 11px), calc(var(--py) * 8px), 0) scale(0.98);
  }
  to {
    opacity: 1;
    transform: translate3d(calc(var(--px) * 11px), calc(var(--py) * 8px), 0) scale(1);
  }
}

/* 近景虚焦光斑：移动得更快，和远景光束形成视差纵深 */
.splash-fore {
  position: absolute;
  inset: 0;
  z-index: 3;
  transform: translate3d(calc(var(--px) * 24px), calc(var(--py) * 16px), 0);
  animation: fore-in 3s ease 1.1s both;
  pointer-events: none;
}

@keyframes fore-in {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}

.fore-orb {
  position: absolute;
  border-radius: 50%;
  filter: blur(36px);
  mix-blend-mode: screen;
  opacity: 0.5;
}

.fore-orb-a {
  width: 22vw;
  height: 22vw;
  left: -9vw;
  bottom: -7vw;
  background: radial-gradient(circle, rgba(96, 205, 210, 0.38) 0%, rgba(96, 205, 210, 0.12) 45%, transparent 70%);
  animation: orb-a 15s ease-in-out infinite alternate;
  translate: calc(var(--wind) * 42px) 0;
}

.fore-orb-b {
  width: 17vw;
  height: 17vw;
  right: 2vw;
  bottom: 16vh;
  background: radial-gradient(circle, rgba(255, 231, 188, 0.34) 0%, rgba(255, 231, 188, 0.1) 46%, transparent 70%);
  animation: orb-b 19s ease-in-out infinite alternate;
  translate: calc(var(--wind) * -32px) 0;
}

@keyframes orb-a {
  from {
    transform: translate3d(0, 0, 0) scale(0.95);
  }
  to {
    transform: translate3d(3vw, -5vh, 0) scale(1.1);
  }
}

@keyframes orb-b {
  from {
    transform: translate3d(0, 0, 0) scale(1);
  }
  to {
    transform: translate3d(-2vw, 4vh, 0) scale(1.12);
  }
}

.splash-vignette {
  position: absolute;
  inset: 0;
  z-index: 4;
  pointer-events: none;
  background:
    linear-gradient(90deg, rgba(255, 253, 246, 0.93) 0%, rgba(255, 253, 246, 0.82) 20%, rgba(255, 252, 244, 0.56) 40%, rgba(255, 252, 244, 0.16) 62%, rgba(255, 252, 244, 0) 78%),
    linear-gradient(0deg, rgba(255, 252, 245, 0.62) 0%, rgba(255, 252, 245, 0) 26%),
    radial-gradient(ellipse 92% 92% at 62% 46%, rgba(5, 34, 46, 0) 54%, rgba(5, 34, 46, 0.18) 100%);
}

.splash-grain {
  position: absolute;
  inset: 0;
  z-index: 5;
  pointer-events: none;
  opacity: 0.05;
  mix-blend-mode: soft-light;
  background-image: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='160' height='160'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='.9' numOctaves='3' stitchTiles='stitch'/%3E%3C/filter%3E%3Crect width='100%25' height='100%25' filter='url(%23n)'/%3E%3C/svg%3E");
}

/* ---------- 一次性的流星：给「星光不问赶路人」一个记忆点 ---------- */

.splash-meteor {
  position: absolute;
  z-index: 3;
  height: 1.5px;
  border-radius: 999px;
  background: linear-gradient(
    90deg,
    rgba(255, 247, 220, 0) 0%,
    rgba(255, 246, 215, 0.24) 42%,
    rgba(255, 250, 233, 0.9) 94%,
    #fffef5 100%
  );
  filter: drop-shadow(0 0 5px rgba(255, 232, 167, 0.95)) drop-shadow(0 0 12px rgba(255, 224, 161, 0.45));
  mix-blend-mode: screen;
  pointer-events: none;
  animation: meteor-fall 1.2s cubic-bezier(0.26, 0.42, 0.55, 1) both;
  will-change: translate, opacity;
}

@keyframes meteor-fall {
  0% {
    opacity: 0;
    translate: 0 0;
  }
  10% {
    opacity: 0.9;
  }
  68% {
    opacity: 0.8;
  }
  100% {
    opacity: 0;
    translate: var(--meteor-dx) var(--meteor-dy);
  }
}

/* ---------- 视口内缘的一圈光：绕一圈又回到起点，不出框 ---------- */

.splash-frame {
  --frame-inset: clamp(8px, 0.9vw, 16px);
  position: absolute;
  left: var(--frame-inset);
  top: var(--frame-inset);
  width: calc(100% - var(--frame-inset) - var(--frame-inset));
  height: calc(100% - var(--frame-inset) - var(--frame-inset));
  z-index: 24;
  overflow: visible;
  pointer-events: none;
}

.splash-frame rect {
  fill: none;
}

.frame-base {
  stroke: rgba(255, 255, 255, 0.32);
  stroke-width: 1px;
}

.frame-trail {
  stroke: rgba(255, 246, 220, 0.94);
  stroke-width: 1.6px;
  stroke-linecap: round;
  stroke-dasharray: 68 932;
  filter: drop-shadow(0 0 3px rgba(255, 236, 176, 0.9));
  animation: frame-travel var(--frame-cycle) linear infinite;
}

@keyframes frame-travel {
  from {
    stroke-dashoffset: 0;
  }
  to {
    stroke-dashoffset: -1000;
  }
}

/* ---------- 顶栏 ---------- */

.splash-top {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  padding: clamp(20px, 4vh, 42px) clamp(22px, 4.4vw, 70px);
}

.splash-brand {
  display: inline-flex;
  align-items: center;
  gap: 12px;
  animation: splash-drop 1s cubic-bezier(0.22, 0.61, 0.36, 1) 0.15s both;
}

.splash-brand-mark {
  width: 42px;
  height: 42px;
  border-radius: 14px;
  display: grid;
  place-items: center;
  color: #19515a;
  border: 1px solid rgba(255, 255, 255, 0.75);
  background: linear-gradient(145deg, rgba(255, 255, 255, 0.62), rgba(255, 255, 255, 0.26));
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.85), 0 8px 22px rgba(9, 54, 66, 0.18);
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
}

.splash-brand-text {
  display: flex;
  flex-direction: column;
  gap: 1px;
  line-height: 1.2;
}

.splash-brand-title {
  font-family: var(--splash-serif);
  font-size: 21px;
  letter-spacing: 0.16em;
  color: #0f3441;
}

.splash-brand-sub {
  font-size: 9.5px;
  letter-spacing: 0.32em;
  color: rgba(15, 66, 76, 0.55);
}

.splash-skip {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 10px 15px 10px 18px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.72);
  background: rgba(255, 255, 255, 0.4);
  color: rgba(12, 50, 60, 0.88);
  font-family: inherit;
  font-size: clamp(11.5px, 0.84vw, 13.5px);
  letter-spacing: 0.09em;
  cursor: pointer;
  box-shadow: 0 8px 24px rgba(12, 61, 74, 0.1), inset 0 1px 0 rgba(255, 255, 255, 0.6);
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
  transition: background 0.28s ease, border-color 0.28s ease, color 0.28s ease, transform 0.28s ease;
  animation: splash-drop 1s cubic-bezier(0.22, 0.61, 0.36, 1) 0.3s both;
}

.splash-skip:hover {
  background: rgba(255, 255, 255, 0.68);
  border-color: rgba(255, 255, 255, 0.95);
  color: #0b2a34;
  transform: translateY(-1px);
}

.splash-skip-ico {
  display: inline-flex;
  transition: transform 0.28s ease;
}

.splash-skip:hover .splash-skip-ico {
  transform: translateX(3px);
}

/* ---------- 主文案 ---------- */

.splash-main {
  position: absolute;
  inset: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  padding: 0 clamp(22px, 6.8vw, 118px);
  transform: translate3d(calc(var(--px) * -5px), calc(var(--py) * -4px), 0);
  transition: opacity 0.5s ease, transform 0.68s cubic-bezier(0.4, 0, 0.2, 1);
}

.splash-hero {
  max-width: min(920px, 70vw);
  padding-top: 4vh;
}

.splash-eyebrow {
  display: flex;
  align-items: center;
  gap: 14px;
  font-size: clamp(10px, 0.78vw, 12.5px);
  letter-spacing: 0.34em;
  color: rgba(12, 72, 82, 0.68);
  animation: fade-rise 0.9s cubic-bezier(0.22, 0.61, 0.36, 1) 0.38s both;
}

.splash-eyebrow::before {
  content: "";
  width: clamp(24px, 2.4vw, 38px);
  height: 1px;
  background: linear-gradient(90deg, rgba(15, 93, 99, 0) 0%, rgba(15, 93, 99, 0.56) 100%);
}

.splash-title {
  position: relative;
  display: flex;
  align-items: center;
  margin: clamp(18px, 2.6vh, 30px) 0 0;
  min-height: calc(2.38 * clamp(2.9rem, min(6vw, 10.8vh), 6rem));
  font-family: var(--splash-serif);
  font-weight: 400;
  letter-spacing: 0.025em;
  color: #0e3341;
  text-shadow: 0 1px 24px rgba(255, 255, 248, 0.55);
}

.splash-quote {
  display: block;
  font-size: calc(clamp(2.9rem, min(6vw, 10.8vh), 6rem) * var(--quote-scale, 1));
  line-height: 1.19;
  transform-origin: left center;
  text-shadow: 0 1px 24px rgba(255, 255, 248, 0.55);
}

.quote-line {
  --char-ink: #0e3341;
  display: block;
  white-space: nowrap;
  padding-right: 0.08em;
}

.quote-line:last-child {
  --char-ink: #8a6124;
  color: #8a6124;
}

/*
 * 标题不再整块浮起：每个字从过曝的白金色被「光」依次读回墨色。
 * 第二个颜色从 .quote-line 的 --char-ink 取，末行自然是金色。
 */
.quote-char {
  display: inline-block;
  white-space: pre;
  animation: char-read var(--char-dur, 820ms) cubic-bezier(0.16, 0.72, 0.24, 1) both;
  animation-delay: calc(var(--quote-delay, 0ms) + var(--ci, 0) * var(--char-stagger, 36ms));
}

@keyframes char-read {
  0% {
    opacity: 0;
    color: #fffef2;
    text-shadow: 0 0 16px rgba(255, 250, 220, 0.95), 0 0 36px rgba(255, 226, 160, 0.75);
    filter: blur(7px);
    transform: translateY(0.2em) scale(0.985);
  }
  32% {
    opacity: 1;
    color: #fff9dd;
    filter: blur(2.4px);
  }
  70% {
    opacity: 1;
    filter: blur(0);
    text-shadow: 0 1px 24px rgba(255, 255, 248, 0.55);
  }
  100% {
    opacity: 1;
    color: var(--char-ink, #0e3341);
    text-shadow: 0 1px 24px rgba(255, 255, 248, 0.55);
    filter: blur(0);
    transform: translateY(0) scale(1);
  }
}

/* 换句时按旧/新字号的比例补间缩放，避免长短句切换时字号「咯噔」一下 */
.quote-swap-enter-active {
  position: relative;
  z-index: 2;
  animation: quote-fit 600ms cubic-bezier(0.16, 1, 0.3, 1) both;
}

@keyframes quote-fit {
  from {
    transform: scale(var(--fit-from, 1));
  }
  to {
    transform: scale(1);
  }
}

.quote-swap-leave-active {
  position: absolute;
  left: 0;
  top: 50%;
  width: 100%;
  z-index: 1;
  translate: 0 -50%;
  pointer-events: none;
}

/* 旧句被风逐字吹散：越靠后的字飞得越远，像一句话被风带走 */
.quote-swap-leave-active .quote-char {
  animation: char-blow 520ms cubic-bezier(0.45, 0.05, 0.7, 0.4) both;
  animation-delay: calc(var(--ci, 0) * 14ms);
}

@keyframes char-blow {
  0% {
    opacity: 1;
    filter: blur(0);
    transform: translate3d(0, 0, 0) rotate(0deg);
  }
  100% {
    opacity: 0;
    filter: blur(6px);
    transform: translate3d(calc(16px + var(--ci, 0) * 3px), calc(-10px - var(--ci, 0) * 0.9px), 0)
      rotate(calc(4deg + var(--ci, 0) * 0.55deg));
  }
}

.splash-lede {
  margin: clamp(16px, 2.6vh, 28px) 0 0;
  max-width: 35em;
  font-size: clamp(13.5px, 1.14vw, 17.5px);
  line-height: 1.95;
  letter-spacing: 0.045em;
  color: rgba(16, 58, 68, 0.74);
  text-shadow: 0 1px 18px rgba(255, 255, 255, 0.5);
  animation: fade-rise 0.9s cubic-bezier(0.22, 0.61, 0.36, 1) 0.82s both;
}

.splash-chips {
  list-style: none;
  display: flex;
  flex-wrap: wrap;
  gap: 8px 10px;
  margin: clamp(14px, 2.2vh, 24px) 0 0;
  padding: 0;
  animation: fade-rise 0.9s cubic-bezier(0.22, 0.61, 0.36, 1) 0.94s both;
}

.splash-chips li {
  --demo: #2f9b9d;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 30px;
  padding: 0 13px 0 11px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.68);
  background: rgba(255, 255, 255, 0.44);
  color: rgba(15, 58, 68, 0.8);
  font-size: clamp(11px, 0.82vw, 13px);
  letter-spacing: 0.06em;
  cursor: default;
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  box-shadow: 0 6px 18px rgba(20, 76, 90, 0.07), inset 0 1px 0 rgba(255, 255, 255, 0.55);
  transition: background 0.28s ease, border-color 0.28s ease, color 0.28s ease;
}

.splash-chips li:nth-child(2) {
  --demo: #c79643;
}

.splash-chips li:nth-child(3) {
  --demo: #5b98b8;
}

.splash-chips li:hover {
  background: rgba(255, 255, 255, 0.62);
  border-color: rgba(255, 255, 255, 0.92);
  color: rgba(12, 50, 60, 0.92);
}

.splash-chips li:focus-visible {
  outline: 2px solid rgba(14, 74, 86, 0.5);
  outline-offset: 3px;
}

/* 三个 chip 各自的小型演示动画：只在 hover / 键盘 focus 时发生 */
.chip-demo {
  position: relative;
  flex: 0 0 auto;
  display: inline-flex;
  color: var(--demo);
}

.is-form .chip-demo {
  width: 18px;
  height: 12px;
  border: 1px solid rgba(47, 155, 157, 0.36);
  border-color: color-mix(in srgb, currentColor 36%, transparent);
  border-radius: 3px;
}

.is-form .chip-demo::before {
  content: "";
  position: absolute;
  left: 3px;
  top: 4px;
  width: 5px;
  height: 1.5px;
  border-radius: 1px;
  background: currentColor;
  opacity: 0.52;
  transform-origin: left center;
}

.is-form .chip-demo::after {
  content: "";
  position: absolute;
  left: 11.5px;
  top: 2.5px;
  width: 1px;
  height: 5px;
  border-radius: 1px;
  background: currentColor;
  opacity: 0;
}

.is-form:hover .chip-demo::before,
.is-form:focus-visible .chip-demo::before {
  animation: chip-fill 0.68s cubic-bezier(0.2, 0.7, 0.2, 1) both;
}

.is-form:hover .chip-demo::after,
.is-form:focus-visible .chip-demo::after {
  animation: chip-caret 0.68s linear both;
}

@keyframes chip-fill {
  0% {
    width: 0;
    opacity: 0.35;
  }
  100% {
    width: 8px;
    opacity: 1;
  }
}

@keyframes chip-caret {
  0%,
  22% {
    opacity: 0;
  }
  30%,
  48% {
    opacity: 1;
  }
  56%,
  72% {
    opacity: 0;
  }
  80%,
  100% {
    opacity: 0.75;
  }
}

.is-reply .chip-demo {
  width: 17px;
  height: 12px;
  align-items: center;
  justify-content: center;
  gap: 2.5px;
}

.is-reply .chip-demo i {
  display: block;
  width: 2px;
  height: 4px;
  border-radius: 1px;
  background: currentColor;
  opacity: 0.55;
}

.is-reply .chip-demo i:nth-child(2) {
  height: 7px;
}

.is-reply .chip-demo i:nth-child(3) {
  height: 5px;
}

.is-reply:hover .chip-demo i,
.is-reply:focus-visible .chip-demo i {
  animation: chip-signal 0.74s ease-in-out both;
}

.is-reply:hover .chip-demo i:nth-child(2),
.is-reply:focus-visible .chip-demo i:nth-child(2) {
  animation-delay: 0.08s;
}

.is-reply:hover .chip-demo i:nth-child(3),
.is-reply:focus-visible .chip-demo i:nth-child(3) {
  animation-delay: 0.16s;
}

@keyframes chip-signal {
  0%,
  100% {
    transform: scaleY(1);
    opacity: 0.55;
  }
  30% {
    transform: scaleY(1.9);
    opacity: 1;
  }
  55% {
    transform: scaleY(0.6);
    opacity: 0.8;
  }
  75% {
    transform: scaleY(1.4);
    opacity: 0.95;
  }
}

.is-local .chip-demo {
  width: 12px;
  height: 12px;
  align-items: center;
  justify-content: center;
  border: 1px solid rgba(91, 152, 184, 0.4);
  border-color: color-mix(in srgb, currentColor 42%, transparent);
  border-radius: 3.5px;
}

.is-local .chip-demo::after {
  content: "";
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: currentColor;
  opacity: 0.58;
}

.is-local:hover .chip-demo,
.is-local:focus-visible .chip-demo {
  animation: chip-box 0.72s ease both;
}

.is-local:hover .chip-demo::after,
.is-local:focus-visible .chip-demo::after {
  animation: chip-lock-dot 0.72s ease both;
}

@keyframes chip-box {
  0%,
  100% {
    border-color: color-mix(in srgb, currentColor 42%, transparent);
    box-shadow: inset 0 0 0 0 transparent;
  }
  40% {
    border-color: currentColor;
    box-shadow: inset 0 0 0 1.5px rgba(91, 152, 184, 0.12), inset 0 0 6px rgba(91, 152, 184, 0.45);
  }
}

@keyframes chip-lock-dot {
  0%,
  100% {
    transform: scale(1);
    opacity: 0.58;
  }
  45% {
    transform: scale(1.28);
    opacity: 1;
  }
}

.splash-cta-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px 22px;
  margin-top: clamp(22px, 3.8vh, 42px);
  /* 进入按钮很早就出现，文字读没读完都能点它直接走 */
  animation: fade-rise 0.6s cubic-bezier(0.22, 0.61, 0.36, 1) 0.2s both;
}

.splash-enter {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  height: clamp(50px, 6.5vh, 64px);
  padding: 0 clamp(24px, 2.5vw, 36px) 0 clamp(26px, 2.6vw, 40px);
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.24);
  background: linear-gradient(112deg, #0d3e4b 0%, #105764 55%, #1f7c78 100%);
  color: #f8f4e3;
  font-family: inherit;
  font-size: clamp(15px, 1.22vw, 18px);
  font-weight: 700;
  letter-spacing: 0.16em;
  cursor: pointer;
  overflow: hidden;
  box-shadow:
    0 18px 44px rgba(7, 42, 54, 0.32),
    inset 0 1px 0 rgba(255, 255, 255, 0.22),
    inset 0 -2px 0 rgba(0, 0, 0, 0.14);
  transition: transform 0.32s cubic-bezier(0.22, 0.61, 0.36, 1), box-shadow 0.32s ease, filter 0.32s ease;
}

.splash-enter::after {
  content: "";
  position: absolute;
  top: -80%;
  left: -35%;
  width: 26%;
  height: 260%;
  background: linear-gradient(90deg, transparent, rgba(255, 255, 255, 0.62), transparent);
  transform: skewX(-22deg);
  opacity: 0;
  animation: cta-shine 6.2s ease-in-out 2.8s infinite;
  pointer-events: none;
}

@keyframes cta-shine {
  0%,
  58% {
    left: -35%;
    opacity: 0;
  }
  66% {
    opacity: 1;
  }
  100% {
    left: 130%;
    opacity: 0;
  }
}

.splash-enter:hover {
  transform: translateY(-3px);
  filter: brightness(1.04);
  box-shadow:
    0 24px 58px rgba(7, 42, 54, 0.4),
    inset 0 1px 0 rgba(255, 255, 255, 0.26),
    inset 0 -2px 0 rgba(0, 0, 0, 0.14);
}

.splash-enter:active {
  transform: translateY(-1px) scale(0.985);
}

.splash-enter:focus-visible,
.splash-skip:focus-visible {
  outline: 2px solid rgba(14, 74, 86, 0.62);
  outline-offset: 4px;
}

.splash-enter-ico {
  display: inline-flex;
  transition: transform 0.3s cubic-bezier(0.22, 0.61, 0.36, 1);
}

.splash-enter:hover .splash-enter-ico {
  transform: translateX(5px);
}

.splash-note {
  color: rgba(24, 68, 78, 0.66);
  font-size: clamp(11px, 0.82vw, 13px);
  line-height: 1.75;
  letter-spacing: 0.08em;
}

/* ---------- 页脚 ---------- */

.splash-foot {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 12;
  display: flex;
  justify-content: space-between;
  gap: 12px 24px;
  flex-wrap: wrap;
  padding: clamp(16px, 3vh, 30px) clamp(22px, 4.4vw, 70px);
  font-size: clamp(10px, 0.72vw, 12px);
  letter-spacing: 0.14em;
  color: rgba(14, 61, 72, 0.56);
  pointer-events: none;
}

.splash-foot span {
  animation: fade-rise 0.9s cubic-bezier(0.22, 0.61, 0.36, 1) 0.98s both;
}

/* 和边框上的流光同一个 19s 周期：光绕到左下角时，这句话刚好亮一下 */
.splash-foot .splash-local {
  animation: fade-rise 0.9s cubic-bezier(0.22, 0.61, 0.36, 1) 0.98s both,
    local-glow var(--frame-cycle, 19s) linear var(--glow-delay, 0s) infinite;
}

@keyframes local-glow {
  0%,
  44% {
    color: rgba(14, 61, 72, 0.56);
    text-shadow: 0 0 0 rgba(255, 244, 210, 0);
  }
  50% {
    color: rgba(24, 74, 78, 0.92);
    text-shadow: 0 0 10px rgba(255, 246, 214, 0.95), 0 0 24px rgba(255, 230, 170, 0.55);
  }
  56%,
  100% {
    color: rgba(14, 61, 72, 0.56);
    text-shadow: 0 0 0 rgba(255, 244, 210, 0);
  }
}

/* ---------- 入场通用关键帧 ---------- */

@keyframes fade-rise {
  from {
    opacity: 0;
    transform: translateY(16px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes splash-drop {
  from {
    opacity: 0;
    transform: translateY(-14px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

/* ---------- 点击进入：文案化沙被风带走 → 湖光回拢 → 泛白交接 ---------- */

.splash.is-entering .splash-main {
  opacity: 0;
  transform: translate3d(0, -18px, 0) scale(1.02);
}

/* 粒子字模就绪时：原文案几乎原地淡出，把它交给同一位置的沙粒（而不是上浮淡出） */
.splash.is-dusting .splash-main {
  opacity: 0;
  transform: none;
  filter: blur(2px);
  transition: opacity 0.16s linear, filter 0.16s linear;
}

/* 湖面反光被「收」回太阳：一道横向的湖光先亮起来，再由 bloom 吞掉画面 */
.splash-horizon {
  position: absolute;
  left: 30%;
  right: -4%;
  top: 54%;
  height: 14vh;
  z-index: 6;
  pointer-events: none;
  opacity: 0;
  background:
    linear-gradient(180deg, transparent 44%, rgba(255, 247, 216, 0.75) 50%, transparent 56%),
    radial-gradient(ellipse 55% 46% at 68% 50%, rgba(255, 249, 224, 0.95) 0%, rgba(255, 237, 180, 0.55) 34%, transparent 72%);
  filter: blur(10px);
  mix-blend-mode: screen;
  transform-origin: 68% 50%;
  transform: scale(0.4, 0.2);
}

.splash.is-entering .splash-horizon {
  animation: enter-horizon 0.6s cubic-bezier(0.22, 0.7, 0.3, 1) 0.22s both;
}

@keyframes enter-horizon {
  0% {
    opacity: 0;
    transform: scale(0.35, 0.18);
  }
  40% {
    opacity: 1;
    transform: scale(0.9, 0.8);
  }
  100% {
    opacity: 0.9;
    transform: scale(1.55, 1.5);
  }
}

.splash-bloom {
  position: absolute;
  inset: 0;
  z-index: 30;
  pointer-events: none;
  opacity: 0;
  background: radial-gradient(
    ellipse 72% 72% at 72% 24%,
    rgba(255, 253, 240, 0.98) 0%,
    rgba(255, 246, 212, 0.85) 26%,
    rgba(255, 238, 185, 0.42) 50%,
    rgba(255, 235, 178, 0) 80%
  );
  transform: scale(0.4);
  transform-origin: 72% 24%;
}

.splash.is-entering .splash-bloom {
  animation: enter-bloom 0.74s cubic-bezier(0.3, 0.08, 0.2, 1) 0.36s both;
}

/* 最后一层平涂的暖白：bloom 的中心再亮，也保证转场前一帧是整屏白 */
.splash-bloom::after {
  content: "";
  position: absolute;
  inset: 0;
  background: #fff9ea;
  opacity: 0;
}

.splash.is-entering .splash-bloom::after {
  animation: enter-white 0.24s ease-in 0.68s both;
}

@keyframes enter-bloom {
  0% {
    opacity: 0;
    transform: scale(0.4);
  }
  45% {
    opacity: 0.9;
  }
  100% {
    opacity: 1;
    transform: scale(1.9);
  }
}

@keyframes enter-white {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}

/* ---------- 自适应 ---------- */

@media (max-width: 900px) {
  .splash-base {
    background-position: 38% 50%;
  }

  .splash-vignette {
    background:
      linear-gradient(180deg, rgba(255, 253, 246, 0.48) 0%, rgba(255, 253, 246, 0.12) 22%, rgba(255, 253, 246, 0.14) 50%, rgba(255, 252, 245, 0.56) 100%),
      linear-gradient(90deg, rgba(255, 253, 246, 0.42) 0%, rgba(255, 253, 246, 0.2) 55%, rgba(255, 253, 246, 0) 100%),
      radial-gradient(ellipse 96% 92% at 60% 46%, rgba(5, 34, 46, 0) 56%, rgba(5, 34, 46, 0.15) 100%);
  }

  .splash-main {
    padding: 0 clamp(22px, 7vw, 56px);
  }

  .splash-hero {
    max-width: none;
  }

  .splash-title {
    min-height: calc(2.38 * clamp(2.5rem, min(10.2vw, 9.2vh), 5rem) * 0.9);
    letter-spacing: 0.015em;
  }

  .splash-quote {
    font-size: calc(clamp(2.5rem, min(10.2vw, 9.2vh), 5rem) * var(--quote-scale, 1) * 0.9);
  }

  .splash-lede br {
    display: none;
  }

  .splash-sun {
    width: 120vw;
    height: 120vw;
    max-width: none;
    max-height: none;
  }

  .splash-rays {
    --ray-x: 75%;
  }

  .splash-foot {
    justify-content: flex-start;
  }

  .splash-foot span:last-child {
    display: none;
  }
}

@media (max-width: 520px) {
  .splash-top {
    padding: 18px;
  }

  .splash-brand-mark {
    width: 36px;
    height: 36px;
    border-radius: 12px;
  }

  .splash-brand-title {
    font-size: 18px;
  }

  .splash-brand-sub {
    font-size: 8.5px;
  }

  .splash-skip {
    padding: 8px 12px 8px 14px;
    font-size: 11px;
    letter-spacing: 0.05em;
  }

  .splash-main {
    padding: 0 22px;
  }

  .splash-title {
    min-height: calc(2.38 * clamp(2.05rem, 10.4vw, 3.4rem) * 0.9);
    letter-spacing: 0.015em;
  }

  .splash-quote {
    font-size: calc(clamp(2.05rem, 10.4vw, 3.4rem) * var(--quote-scale, 1) * 0.9);
    line-height: 1.22;
  }

  .splash-lede {
    font-size: 13px;
    line-height: 1.9;
  }

  .splash-cta-row {
    gap: 12px 16px;
    margin-top: 24px;
  }

  .splash-enter {
    height: 52px;
    padding: 0 24px;
    font-size: 15px;
    letter-spacing: 0.13em;
  }

  .splash-note {
    flex-basis: 100%;
    font-size: 11px;
  }

  .splash-foot {
    padding: 16px 22px 20px;
    font-size: 10px;
    letter-spacing: 0.1em;
  }
}

@media (max-height: 620px) {
  .splash-chips {
    display: none;
  }

  .splash-hero {
    padding-top: 2vh;
  }
}

@media (prefers-reduced-motion: reduce) {
  .splash *,
  .splash *::before,
  .splash *::after {
    animation: none !important;
    transition: none !important;
  }

  .splash .frame-trail {
    display: none;
  }
}
</style>
