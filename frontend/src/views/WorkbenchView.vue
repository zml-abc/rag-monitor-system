<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import WorkbenchRail from '@/components/workbench/WorkbenchRail.vue'
import WbIcon from '@/components/workbench/WbIcon.vue'
import BotStatusStrip from '@/components/workbench/BotStatusStrip.vue'
import BotStatusChip from '@/components/workbench/BotStatusChip.vue'
import FormModule from '@/components/workbench/form/FormModule.vue'
import MonitorModule from '@/components/workbench/monitor/MonitorModule.vue'
import type { FontSize } from '@/components/workbench/types'
import { useBotStatusStore } from '@/stores/botStatus'

interface DemoTask {
  id: number
  title: string
  date: string | null
  start: string | null
  duration: number | null
  done: boolean
  tag: string
  createdAt: string
  updatedAt: string
}

interface ParsedQuick {
  title: string
  date: string | null
  time: string | null
  duration: number | null
  hasTime: boolean
}

interface TrailParticle {
  x: number
  y: number
  vx: number
  vy: number
  life: number
  maxLife: number
  size: number
  color: string
  alpha: number
}

interface RippleWave {
  x: number
  y: number
  age: number
  maxAge: number
  maxRadius: number
  delay: number
  alpha: number
  color: string
  width: number
}

const route = useRoute()
const router = useRouter()
const initialMenu = typeof route.query.menu === 'string' ? route.query.menu : ''
const THEME_KEY = 'rag-workbench-theme'
const EFFECTS_KEY = 'rag-workbench-effects'
const FONT_KEY = 'rag-workbench-font-size'
const TASKS_KEY = 'rag-workbench-tasks-v1'
const TARGETS = [
  { key: 'today', label: '今天' },
  { key: 'tomorrow', label: '明天' },
  { key: 'week', label: '本周' },
] as const
type QuickTarget = (typeof TARGETS)[number]['key']

const now = ref(new Date())
const active = ref(initialMenu === 'form' || initialMenu === 'monitor' ? initialMenu : 'tasks')
const initialMonitorTab = typeof route.query.tab === 'string' ? route.query.tab : 'overview'
const initialFormTab = typeof route.query.tab === 'string' ? route.query.tab : 'workbench'
const theme = ref<'dark' | 'light'>(initialTheme())
const effects = ref(false)
const fontSize = ref<FontSize>(initialFontSize())
const formVisited = ref(active.value === 'form')
const railCollapsed = ref(false)
const searchText = ref('')
const searchQuery = ref('')
const searchInput = ref<HTMLInputElement | null>(null)
const formModuleRef = ref<InstanceType<typeof FormModule> | null>(null)
const monitorModuleRef = ref<InstanceType<typeof MonitorModule> | null>(null)
const botStatusStore = useBotStatusStore()
const quick = ref('')
const quickInput = ref<HTMLInputElement | null>(null)
const target = ref<QuickTarget>('today')
const tasks = ref<DemoTask[]>([])
const inboxText = ref('')
const inboxInput = ref<HTMLInputElement | null>(null)
const inboxOpen = ref(false)
const addOpen = ref(false)
const addTitle = ref('')
const addTime = ref('09:00')
const addTitleInput = ref<HTMLInputElement | null>(null)
const editing = ref<DemoTask | null>(null)
const editTitle = ref('')
const editDate = ref('')
const editStart = ref('')
const editDuration = ref('')
const editTag = ref('')
const editTitleInput = ref<HTMLInputElement | null>(null)
const editDateInput = ref<HTMLInputElement | null>(null)
const editStartInput = ref<HTMLInputElement | null>(null)
const dragId = ref<number | null>(null)
const dropActive = ref(false)
const toast = ref('')
const trailCanvas = ref<HTMLCanvasElement | null>(null)
const rippleCanvas = ref<HTMLCanvasElement | null>(null)
let seq = 0
let timer: number | undefined
let toastTimer: number | undefined
let trailCtx: CanvasRenderingContext2D | null = null
let trailParticles: TrailParticle[] = []
let trailFrame = 0
let trailLastTime = 0
let trailDpr = 1
let trailLastPoint: { x: number; y: number; at: number } | null = null
let rippleCtx: CanvasRenderingContext2D | null = null
let rippleWaves: RippleWave[] = []
let rippleFrame = 0
let rippleLastTime = 0
let rippleDpr = 1

const pageMeta: Record<string, { title: string; eyebrow: string; sub: string }> = {
  tasks: { title: '任务/状态管理', eyebrow: 'core · tasks', sub: '今天，写完最重要的事就好。' },
  form: { title: '自动表单生成', eyebrow: 'core · 01', sub: '上传清单与资料，生成可交付的资产信息卡。' },
  monitor: { title: 'AI 自动回复监测', eyebrow: 'core · 02', sub: '回复监测、问答测试与知识条目将在这里展开。' },
  tools: { title: '快捷工具', eyebrow: 'tools · shortcuts', sub: '新增任务、问答测试、导出知识，都在这里。' },
  recent: { title: '最近使用', eyebrow: 'tools · recent', sub: '最近改动的任务与页面会出现在这里。' },
}

const pad2 = (value: number): string => String(value).padStart(2, '0')
const current = computed(() => pageMeta[active.value] ?? pageMeta.tasks)
const showBotChip = computed(() => active.value === 'monitor' || active.value === 'form')
const monitorModelText = computed(() => monitorModuleRef.value?.modelText ?? '模型状态读取中')
const monitorMatchMeta = computed(() => monitorModuleRef.value?.matchMeta ?? '数据连接中…')
const formHealthText = computed(() => formModuleRef.value?.healthText ?? '检测后端中…')
const formHealthClass = computed(() => formModuleRef.value?.healthClass ?? 'muted')
const searchPlaceholder = computed(() => {
  if (active.value === 'monitor') return '搜索知识或工单'
  if (active.value === 'form') return '搜索任务或资料'
  return '搜索任务或知识'
})

function backToWelcome(): void {
  void router.push('/')
}

/* ---------- 日期与时间 ---------- */

function dateKey(date: Date): string {
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}`
}

function todayKey(): string {
  return dateKey(new Date())
}

function isDateKey(key: string): boolean {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(key)
  if (!match) return false
  const year = Number(match[1])
  const month = Number(match[2])
  const day = Number(match[3])
  const date = new Date(year, month - 1, day)
  return date.getFullYear() === year && date.getMonth() === month - 1 && date.getDate() === day
}

function addDaysKey(key: string, days: number): string {
  const [year, month, day] = key.split('-').map(Number)
  const date = new Date(year, month - 1, day)
  date.setDate(date.getDate() + days)
  return dateKey(date)
}

function minutesOfDay(value: string | null): number | null {
  if (!value) return null
  const match = /^(\d{1,2}):(\d{2})$/.exec(value)
  if (!match) return null
  const hours = Number(match[1])
  const minutes = Number(match[2])
  if (hours < 0 || hours > 23 || minutes < 0 || minutes > 59) return null
  return hours * 60 + minutes
}

/* 把浏览器各种写法归一成 HH:mm（"9:00"、"09:00:00" 都接受）。 */
function normalizeStartTime(value: string): string | null {
  const match = /^(\d{1,2}):(\d{2})(?::\d{2})?$/.exec(value.trim())
  if (!match) return null
  const hours = Number(match[1])
  const minutes = Number(match[2])
  if (hours > 23 || minutes > 59) return null
  return `${pad2(hours)}:${pad2(minutes)}`
}

function timeFromMinutes(total: number): string {
  const value = Math.max(0, Math.min(23 * 60 + 59, Math.round(total)))
  return `${pad2(Math.floor(value / 60))}:${pad2(value % 60)}`
}

function formatDuration(minutes: number): string {
  if (minutes < 60) return `${minutes} 分钟`
  const hours = Math.floor(minutes / 60)
  const rest = minutes % 60
  return rest ? `${hours} 小时 ${rest} 分` : `${hours} 小时`
}

function targetDateOf(value: QuickTarget): string {
  if (value === 'tomorrow') return addDaysKey(todayKey(), 1)
  if (value === 'week') return addDaysKey(todayKey(), (7 - new Date().getDay()) % 7)
  return todayKey()
}

function dateHint(key: string): string {
  if (key === todayKey()) return '今天'
  if (key === addDaysKey(todayKey(), 1)) return '明天'
  return `${Number(key.slice(5, 7))}.${Number(key.slice(8, 10))}`
}

/* 待安排列表里跟在任务名后面的时间：具体时间 > 日期 > “时间待定”。 */
function inboxTimeText(task: DemoTask): string {
  if (task.start) return task.date ? `${dateHint(task.date)} ${task.start}` : task.start
  return task.date ? dateHint(task.date) : '时间待定'
}

/* 胶囊的悬停提示：说清楚还缺哪一项，点一下可以直接补。 */
function inboxTimeHint(task: DemoTask): string {
  if (task.start && task.date) return `${dateHint(task.date)} ${task.start} · 点击修改`
  if (task.start) return `${task.start} · 还没选日期，点击补上`
  if (task.date) return `${dateHint(task.date)} · 具体时间未定，点击补上`
  return '点击设置日期和时间'
}

/* ---------- 今日派生数据 ---------- */

const today = computed(() => dateKey(now.value))
const dayTasks = computed(() =>
  tasks.value
    .filter((task) => task.date === today.value && task.start !== null)
    .slice()
    .sort((left, right) => (minutesOfDay(left.start) ?? 0) - (minutesOfDay(right.start) ?? 0)),
)
const inboxTasks = computed(() => tasks.value.filter((task) => !task.date || !task.start))
const otherDayCount = computed(
  () => tasks.value.filter((task) => task.date !== null && task.date !== today.value && task.start !== null).length,
)
const doneCount = computed(() => dayTasks.value.filter((task) => task.done).length)
const ratio = computed(() =>
  dayTasks.value.length === 0 ? 0 : Math.round((doneCount.value / dayTasks.value.length) * 100),
)
const nowMinutes = computed(() => now.value.getHours() * 60 + now.value.getMinutes())
const activeTask = computed(
  () =>
    dayTasks.value.find((task) => {
      if (task.done) return false
      const start = minutesOfDay(task.start)
      if (start === null) return false
      return nowMinutes.value >= start && nowMinutes.value < start + (task.duration ?? 60)
    }) ?? null,
)
const nextTask = computed(
  () =>
    dayTasks.value.find((task) => {
      if (task.done) return false
      const start = minutesOfDay(task.start)
      return start !== null && start > nowMinutes.value
    }) ?? null,
)
/* ---------- 顶栏搜索 ---------- */

const searchKeyword = computed(() => searchQuery.value.trim().toLowerCase())
const searching = computed(() => searchKeyword.value.length > 0)

function matchesSearch(task: DemoTask): boolean {
  const keyword = searchKeyword.value
  if (!keyword) return true
  return `${task.title} ${task.tag}`.toLowerCase().includes(keyword)
}

const visibleDayTasks = computed(() => dayTasks.value.filter(matchesSearch))
const visibleInboxTasks = computed(() => inboxTasks.value.filter(matchesSearch))
const searchHits = computed(() => visibleDayTasks.value.length + visibleInboxTasks.value.length)

function submitSearch(): void {
  const keyword = searchText.value.trim()
  if (!keyword) {
    searchQuery.value = ''
    nextTick(() => searchInput.value?.focus())
    flash('输入关键词，再按回车或点「搜索」')
    return
  }
  searchQuery.value = keyword
  if (active.value === 'form') {
    formModuleRef.value?.applySearch(keyword)
    flash(`已在表单工作台搜索「${keyword}」`)
    return
  }
  if (active.value === 'monitor') {
    monitorModuleRef.value?.applySearch(keyword)
    flash(`已在知识条目里搜索「${keyword}」`)
    return
  }
  if (active.value === 'tasks') {
    flash(
      searchHits.value
        ? `找到 ${searchHits.value} 项与「${keyword}」相关的任务`
        : `没有找到与「${keyword}」相关的任务`,
    )
    return
  }
  flash('这个页面还没有可搜索的内容')
}

function clearSearch(): void {
  searchText.value = ''
  searchQuery.value = ''
  if (active.value === 'form') formModuleRef.value?.applySearch('')
  if (active.value === 'monitor') monitorModuleRef.value?.applySearch('')
}

/* ---------- 自然语言快速添加 ---------- */

const parsedQuick = computed(() => parseQuickAdd(quick.value, targetDateOf(target.value)))
const quickLabel = computed(() => {
  const parsed = parsedQuick.value
  if (!parsed.title) return ''
  if (!parsed.hasTime || !parsed.time || !parsed.date) return '未识别时间 · 加入待安排'
  return `${dateHint(parsed.date)} ${parsed.time}${parsed.duration ? ` · ${formatDuration(parsed.duration)}` : ''}`
})

function stripMatch(value: string, match: RegExpMatchArray): string {
  const index = match.index ?? 0
  return value.slice(0, index) + ' ' + value.slice(index + match[0].length)
}

function parseQuickAdd(text: string, targetDate: string): ParsedQuick {
  const raw = text.trim()
  if (!raw) return { title: '', date: null, time: null, duration: null, hasTime: false }

  let rest = raw
  let date = targetDate
  const relative = rest.match(/^(今天|今日|明天|明日|后天|大后天)/)

  if (relative) {
    const offsets: Record<string, number> = { 今天: 0, 今日: 0, 明天: 1, 明日: 1, 后天: 2, 大后天: 3 }
    date = addDaysKey(todayKey(), offsets[relative[1]])
    rest = rest.slice(relative[0].length).trim()
  } else {
    const iso = rest.match(/^(\d{4})-(\d{1,2})-(\d{1,2})\s*/)
    const monthDay = rest.match(/^(\d{1,2})月(\d{1,2})[日号]\s*/)
    if (iso) {
      const key = `${iso[1]}-${pad2(Number(iso[2]))}-${pad2(Number(iso[3]))}`
      if (isDateKey(key)) {
        date = key
        rest = rest.slice(iso[0].length).trim()
      }
    } else if (monthDay) {
      let key = `${new Date().getFullYear()}-${pad2(Number(monthDay[1]))}-${pad2(Number(monthDay[2]))}`
      if (isDateKey(key)) {
        if (key < todayKey()) key = `${new Date().getFullYear() + 1}-${key.slice(5)}`
        date = key
        rest = rest.slice(monthDay[0].length).trim()
      }
    } else {
      const weekday = rest.match(/^(?:本周|这周|周|星期)([一二三四五六日天])/)
      if (weekday) {
        const map: Record<string, number> = { 一: 1, 二: 2, 三: 3, 四: 4, 五: 5, 六: 6, 日: 0, 天: 0 }
        const targetDay = map[weekday[1]]
        let diff = (targetDay - new Date().getDay() + 7) % 7
        if (diff === 0 && !/^(本周|这周)/.test(weekday[0])) diff = 7
        date = addDaysKey(todayKey(), diff)
        rest = rest.slice(weekday[0].length).trim()
      }
    }
  }

  let hours: number | null = null
  let minutes: number | null = null
  const periodMatch = rest.match(/(上午|早上|凌晨|中午|下午|傍晚|晚上|晚间)\s*(\d{1,2})\s*(?:点|[:：])\s*(\d{1,2})?\s*(半)?/)
  if (periodMatch) {
    let nextHours = Number(periodMatch[2])
    const nextMinutes = periodMatch[4] ? 30 : periodMatch[3] ? Number(periodMatch[3]) : 0
    const period = periodMatch[1]
    if (period === '下午' || period === '傍晚' || period === '晚上' || period === '晚间') {
      if (nextHours < 12) nextHours += 12
    } else if (period === '中午') {
      if (nextHours < 11) nextHours += 12
    } else if (nextHours === 12) {
      nextHours = 0
    }
    if (nextHours >= 0 && nextHours <= 23 && nextMinutes >= 0 && nextMinutes <= 59) {
      hours = nextHours
      minutes = nextMinutes
      rest = stripMatch(rest, periodMatch)
    }
  } else {
    const bareMatch = rest.match(/(\d{1,2})\s*(?:点|[:：])\s*(\d{1,2})?\s*(半)?/)
    if (bareMatch) {
      const nextHours = Number(bareMatch[1])
      const nextMinutes = bareMatch[3] ? 30 : bareMatch[2] ? Number(bareMatch[2]) : 0
      if (nextHours >= 0 && nextHours <= 23 && nextMinutes >= 0 && nextMinutes <= 59) {
        hours = nextHours
        minutes = nextMinutes
        rest = stripMatch(rest, bareMatch)
      }
    }
  }
  const time = hours !== null && minutes !== null ? `${pad2(hours)}:${pad2(minutes)}` : null

  let duration: number | null = null
  const hourMatch = rest.match(/(\d+(?:\.\d+)?)\s*(?:个)?\s*(?:小时|h|H)/)
  const minuteMatch = rest.match(/(\d+)\s*(?:分钟|min|m)/)
  if (hourMatch) {
    duration = Math.round(Number(hourMatch[1]) * 60)
    rest = stripMatch(rest, hourMatch)
  } else if (minuteMatch) {
    duration = Number(minuteMatch[1])
    rest = stripMatch(rest, minuteMatch)
  }
  if (duration !== null && (!Number.isFinite(duration) || duration <= 0 || duration > 720)) duration = null

  let title = rest
    .replace(/\s+/g, ' ')
    .replace(/^[,，、:：;；\s]+/, '')
    .replace(/[，,、;；\s]+$/, '')
    .trim()
  if (!title) title = raw

  return { title, date, time, duration, hasTime: time !== null }
}

/* ---------- 任务读写 ---------- */

function nextSlot(day: string = today.value): string {
  let minutes = day === today.value ? nowMinutes.value : 9 * 60
  for (const task of tasks.value) {
    if (task.date !== day || !task.start) continue
    const start = minutesOfDay(task.start)
    if (start === null) continue
    const end = start + (task.duration ?? 30)
    if (end > minutes) minutes = end
  }
  let slot = Math.ceil((minutes + 1) / 30) * 30
  if (slot > 23 * 60 + 30) slot = 23 * 60 + 30
  return timeFromMinutes(slot)
}

function createTask(fields: {
  title: string
  date?: string | null
  start?: string | null
  duration?: number | null
  tag?: string
}): DemoTask {
  seq += 1
  const stamp = new Date().toISOString()
  const hasStart = Boolean(fields.start)
  const task: DemoTask = {
    id: seq,
    title: fields.title,
    date: hasStart ? fields.date ?? todayKey() : null,
    start: hasStart ? fields.start ?? null : null,
    duration: hasStart ? fields.duration ?? null : null,
    done: false,
    tag: fields.tag ?? '',
    createdAt: stamp,
    updatedAt: stamp,
  }
  tasks.value.push(task)
  saveTasks()
  return task
}

function updateTask(id: number, patch: Partial<DemoTask>): void {
  const index = tasks.value.findIndex((task) => task.id === id)
  if (index === -1) return
  tasks.value[index] = { ...tasks.value[index], ...patch, updatedAt: new Date().toISOString() }
  /* 立即落盘：避免保存后紧接着的热更新/刷新把改动回滚成旧数据。 */
  saveTasks()
}

function flash(message: string): void {
  toast.value = message
  if (toastTimer) window.clearTimeout(toastTimer)
  toastTimer = window.setTimeout(() => {
    toast.value = ''
  }, 2400)
}

function submitQuick(): void {
  const parsed = parsedQuick.value
  if (!parsed.title) {
    focusQuick()
    return
  }
  if (parsed.hasTime && parsed.time && parsed.date) {
    createTask({ title: parsed.title, date: parsed.date, start: parsed.time, duration: parsed.duration })
    flash(`已加入${dateHint(parsed.date)}日程 · ${parsed.time}`)
  } else {
    createTask({ title: parsed.title })
    flash('已放进待安排')
  }
  quick.value = ''
  focusQuick()
}

function focusQuick(): void {
  nextTick(() => quickInput.value?.focus())
}

function openInbox(): void {
  inboxOpen.value = true
  nextTick(() => inboxInput.value?.focus())
}

function closeInbox(): void {
  inboxOpen.value = false
  inboxText.value = ''
}

function submitInbox(): void {
  const title = inboxText.value.trim()
  if (!title) {
    inboxInput.value?.focus()
    return
  }
  createTask({ title })
  inboxText.value = ''
  flash('已放进待安排')
  nextTick(() => inboxInput.value?.focus())
}

function openTimelineAdd(): void {
  addTime.value = nextSlot()
  addOpen.value = true
  nextTick(() => addTitleInput.value?.focus())
}

function cancelTimeline(): void {
  addOpen.value = false
  addTitle.value = ''
}

function submitTimeline(): void {
  const title = addTitle.value.trim()
  if (!title) {
    addTitleInput.value?.focus()
    return
  }
  const start = addTime.value || nextSlot()
  createTask({ title, date: today.value, start })
  addTitle.value = ''
  addOpen.value = false
  flash(`已安排到今天 · ${start}`)
}

function scheduleTask(task: DemoTask): void {
  const slot = nextSlot()
  updateTask(task.id, { date: today.value, start: slot })
  flash(`已排到今天 · ${slot}`)
}

function unscheduleTask(id: number): void {
  updateTask(id, { date: null, start: null, duration: null })
  flash('已移回待安排')
}

function toggleTask(task: DemoTask): void {
  updateTask(task.id, { done: !task.done })
}

function removeTask(id: number): void {
  tasks.value = tasks.value.filter((task) => task.id !== id)
  if (editing.value?.id === id) editing.value = null
  saveTasks()
  flash('已删除')
}

function openEditor(task: DemoTask, focus: 'title' | 'start' = 'title'): void {
  editing.value = task
  editTitle.value = task.title
  editDate.value = task.date ?? ''
  editStart.value = task.start ?? ''
  editDuration.value = task.duration ? String(task.duration) : ''
  editTag.value = task.tag
  nextTick(() => {
    if (focus === 'start') editStartInput.value?.focus()
    else editTitleInput.value?.focus()
  })
}

function closeEditor(): void {
  editing.value = null
}

function saveEdit(): void {
  const task = editing.value
  if (!task) return
  /* 以输入框里的实际值为准，避免选择器刚选完就点保存时 v-model 还没刷新。 */
  const title = (editTitleInput.value?.value ?? editTitle.value).trim()
  if (!title) {
    editTitleInput.value?.focus()
    return
  }
  const startRaw = (editStartInput.value?.value ?? editStart.value).trim()
  const start = normalizeStartTime(startRaw)
  if (startRaw && !start) {
    flash('开始时间格式不正确，请用 HH:mm')
    return
  }
  const date: string | null = (editDateInput.value?.value ?? editDate.value) || null
  /* 只填日期时保留日期：任务仍在待安排，但列表里会显示「M.D · 时间待定」。 */
  const scheduledDate: string | null = start ? date ?? todayKey() : date
  const rawDuration = editDuration.value.trim()
  const duration = rawDuration ? Number(rawDuration) : null
  updateTask(task.id, {
    title,
    date: scheduledDate,
    start,
    duration: start && duration !== null && Number.isFinite(duration) && duration > 0 ? Math.round(duration) : null,
    tag: editTag.value.trim(),
  })
  editing.value = null
  if (start) flash(`已安排：${dateHint(scheduledDate ?? todayKey())} ${start}`)
  else if (scheduledDate) flash(`已保存到 ${dateHint(scheduledDate)}；还没填开始时间，仍在待安排`)
  else flash('已保存；日期时间都为空，仍在待安排')
}

function isActive(task: DemoTask): boolean {
  return activeTask.value?.id === task.id
}

function endTime(task: DemoTask): string {
  const start = minutesOfDay(task.start)
  if (start === null) return ''
  return timeFromMinutes(start + (task.duration ?? 60))
}

function taskProgress(task: DemoTask): number {
  const start = minutesOfDay(task.start)
  if (start === null) return 0
  return Math.max(4, Math.min(100, Math.round(((nowMinutes.value - start) / (task.duration ?? 60)) * 100)))
}

/* ---------- 本机持久化 ---------- */

function isStoredTask(value: unknown): value is DemoTask {
  if (!value || typeof value !== 'object') return false
  const item = value as Partial<DemoTask>
  return typeof item.id === 'number' && typeof item.title === 'string'
}

function loadTasks(): void {
  try {
    const raw = localStorage.getItem(TASKS_KEY)
    if (!raw) return
    const parsed: unknown = JSON.parse(raw)
    if (!Array.isArray(parsed)) return
    const restored = parsed.filter(isStoredTask).map((item) => ({
      id: item.id,
      title: item.title,
      date: typeof item.date === 'string' && isDateKey(item.date) ? item.date : null,
      start: typeof item.start === 'string' && minutesOfDay(item.start) !== null ? item.start : null,
      duration: typeof item.duration === 'number' ? item.duration : null,
      done: item.done === true,
      tag: typeof item.tag === 'string' ? item.tag : '',
      createdAt: typeof item.createdAt === 'string' ? item.createdAt : new Date().toISOString(),
      updatedAt: typeof item.updatedAt === 'string' ? item.updatedAt : new Date().toISOString(),
    }))
    tasks.value = restored
    seq = restored.reduce((max, task) => Math.max(max, task.id), seq)
  } catch {
    // 忽略损坏的本机数据，保持空状态
  }
}

function saveTasks(): void {
  try {
    localStorage.setItem(TASKS_KEY, JSON.stringify(tasks.value))
  } catch {
    // 忽略隐私模式下的存储异常
  }
}

/* ---------- 待安排拖拽 ---------- */

function startDrag(task: DemoTask, event: DragEvent): void {
  dragId.value = task.id
  if (event.dataTransfer) {
    event.dataTransfer.effectAllowed = 'move'
    event.dataTransfer.setData('text/plain', String(task.id))
  }
}

function endDrag(): void {
  dragId.value = null
  dropActive.value = false
}

function onTimelineDragOver(event: DragEvent): void {
  if (dragId.value === null) return
  event.preventDefault()
  if (event.dataTransfer) event.dataTransfer.dropEffect = 'move'
  dropActive.value = true
}

function onTimelineDragLeave(event: DragEvent): void {
  const panel = event.currentTarget as HTMLElement | null
  const next = event.relatedTarget as Node | null
  if (panel && next && panel.contains(next)) return
  dropActive.value = false
}

function onTimelineDrop(event: DragEvent): void {
  event.preventDefault()
  const raw = dragId.value ?? Number(event.dataTransfer?.getData('text/plain') || 0)
  dropActive.value = false
  dragId.value = null
  if (!raw) return
  const task = tasks.value.find((item) => item.id === raw)
  if (task) scheduleTask(task)
}

/* ---------- 快捷键 ---------- */

function onGlobalKey(event: KeyboardEvent): void {
  if ((event.ctrlKey || event.metaKey) && (event.key === 'k' || event.key === 'K')) {
    event.preventDefault()
    if (searchQuery.value) searchText.value = searchQuery.value
    nextTick(() => {
      searchInput.value?.focus()
      searchInput.value?.select()
    })
    return
  }
  if (event.key === 'Escape') {
    if (editing.value) {
      closeEditor()
      return
    }
    if (addOpen.value) {
      cancelTimeline()
      return
    }
    if (inboxOpen.value) {
      closeInbox()
      return
    }
    if (searchText.value || searchQuery.value) {
      clearSearch()
      return
    }
  }
  if (active.value !== 'tasks' || event.ctrlKey || event.metaKey || event.altKey) return
  const element = event.target as HTMLElement | null
  const tag = element?.tagName ?? ''
  if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || element?.isContentEditable) return
  if (event.key === 'n' || event.key === 'N') {
    event.preventDefault()
    focusQuick()
  } else if (event.key === 'i' || event.key === 'I') {
    event.preventDefault()
    openInbox()
  }
}

function initialTheme(): 'dark' | 'light' {
  const query = route.query.theme
  if (query === 'light' || query === 'dark') return query
  try {
    return localStorage.getItem(THEME_KEY) === 'dark' ? 'dark' : 'light'
  } catch {
    return 'light'
  }
}

function initialFontSize(): FontSize {
  try {
    const value = localStorage.getItem(FONT_KEY)
    if (value === 'large' || value === 'xlarge') return value
  } catch {
    // 忽略隐私模式下的存储异常
  }
  return 'normal'
}

/* ---------- 鼠标粒子拖尾 ---------- */

function resizeTrail(): void {
  const canvas = trailCanvas.value
  if (!canvas) return
  trailDpr = Math.min(window.devicePixelRatio || 1, 2)
  canvas.width = Math.max(1, Math.round(window.innerWidth * trailDpr))
  canvas.height = Math.max(1, Math.round(window.innerHeight * trailDpr))
  canvas.style.width = `${window.innerWidth}px`
  canvas.style.height = `${window.innerHeight}px`
  trailCtx?.setTransform(trailDpr, 0, 0, trailDpr, 0, 0)
}

function spawnTrail(x: number, y: number): void {
  const light = theme.value === 'light'
  const palette = light
    ? ['86, 156, 174', '118, 178, 192']
    : ['191, 227, 223', '243, 248, 248', '230, 214, 178']
  trailParticles.push({
    x: x + (Math.random() - 0.5) * 3,
    y: y + (Math.random() - 0.5) * 3,
    vx: (Math.random() - 0.5) * 0.14,
    vy: -0.02 - Math.random() * 0.06,
    life: 0,
    maxLife: light ? 440 + Math.random() * 260 : 720 + Math.random() * 340,
    size: light ? 0.9 + Math.random() : 0.8 + Math.random(),
    color: palette[Math.floor(Math.random() * palette.length)],
    alpha: light ? 0.34 + Math.random() * 0.14 : 0.5 + Math.random() * 0.18,
  })
  const limit = light ? 70 : 90
  if (trailParticles.length > limit) {
    trailParticles.splice(0, trailParticles.length - limit)
  }
  if (!trailFrame) {
    trailLastTime = 0
    trailFrame = requestAnimationFrame(renderTrail)
  }
}

function onTrailMove(event: PointerEvent): void {
  if (!effects.value || event.pointerType === 'touch') return
  const at = performance.now()
  const previous = trailLastPoint
  if (previous) {
    const distance = Math.hypot(event.clientX - previous.x, event.clientY - previous.y)
    if (distance < 4 || at - previous.at < 20) return
  }
  trailLastPoint = { x: event.clientX, y: event.clientY, at }
  spawnTrail(event.clientX, event.clientY)
}

function renderTrail(timestamp: number): void {
  trailFrame = 0
  const canvas = trailCanvas.value
  const ctx = trailCtx
  if (!canvas || !ctx) return
  const dt = trailLastTime ? Math.min(40, timestamp - trailLastTime) : 16.7
  trailLastTime = timestamp
  ctx.clearRect(0, 0, window.innerWidth, window.innerHeight)
  const light = theme.value === 'light'
  ctx.globalCompositeOperation = light ? 'source-over' : 'lighter'

  const alive: TrailParticle[] = []
  for (const particle of trailParticles) {
    particle.life += dt
    if (particle.life >= particle.maxLife) continue
    const step = dt / 16.7
    particle.x += particle.vx * step
    particle.y += particle.vy * step
    particle.vx *= 0.99
    particle.vy *= 0.99
    const fade = Math.pow(1 - particle.life / particle.maxLife, 1.35)
    const radius = particle.size * (0.65 + fade * 0.35)
    if (!light) {
      ctx.fillStyle = `rgba(${particle.color}, ${(particle.alpha * fade * 0.12).toFixed(3)})`
      ctx.beginPath()
      ctx.arc(particle.x, particle.y, radius * 2.6, 0, Math.PI * 2)
      ctx.fill()
    }
    ctx.fillStyle = `rgba(${particle.color}, ${(particle.alpha * fade).toFixed(3)})`
    ctx.beginPath()
    ctx.arc(particle.x, particle.y, radius, 0, Math.PI * 2)
    ctx.fill()
    alive.push(particle)
  }
  trailParticles = alive

  if (alive.length) {
    trailFrame = requestAnimationFrame(renderTrail)
  } else {
    trailLastTime = 0
  }
}

function clearTrail(): void {
  trailParticles = []
  trailLastPoint = null
  trailLastTime = 0
  if (trailFrame) {
    cancelAnimationFrame(trailFrame)
    trailFrame = 0
  }
  trailCtx?.clearRect(0, 0, window.innerWidth, window.innerHeight)
}

function setupTrail(): void {
  const canvas = trailCanvas.value
  if (!canvas) return
  trailCtx = canvas.getContext('2d')
  if (!trailCtx) return
  resizeTrail()
  window.addEventListener('resize', resizeTrail)
  window.addEventListener('pointermove', onTrailMove, { passive: true })
}

function teardownTrail(): void {
  window.removeEventListener('resize', resizeTrail)
  window.removeEventListener('pointermove', onTrailMove)
  clearTrail()
  trailCtx = null
}

/* ---------- 背景点击水波纹 ---------- */

function resizeRipple(): void {
  const canvas = rippleCanvas.value
  if (!canvas) return
  rippleDpr = Math.min(window.devicePixelRatio || 1, 2)
  canvas.width = Math.max(1, Math.round(window.innerWidth * rippleDpr))
  canvas.height = Math.max(1, Math.round(window.innerHeight * rippleDpr))
  canvas.style.width = `${window.innerWidth}px`
  canvas.style.height = `${window.innerHeight}px`
  rippleCtx?.setTransform(rippleDpr, 0, 0, rippleDpr, 0, 0)
}

function spawnRipple(x: number, y: number): void {
  const light = theme.value === 'light'
  const color = light ? '42, 112, 132' : '191, 227, 223'
  const waves = [
    { delay: 0, maxRadius: 66 + Math.random() * 22, alpha: light ? 0.2 : 0.24, width: 1.5, maxAge: 850 },
    { delay: 110, maxRadius: 112 + Math.random() * 30, alpha: light ? 0.14 : 0.18, width: 1.1, maxAge: 1150 },
  ]
  for (const wave of waves) {
    rippleWaves.push({
      x,
      y,
      age: 0,
      delay: wave.delay,
      maxAge: wave.maxAge,
      maxRadius: wave.maxRadius,
      alpha: wave.alpha,
      color,
      width: wave.width,
    })
  }
  if (rippleWaves.length > 24) {
    rippleWaves.splice(0, rippleWaves.length - 24)
  }
  if (!rippleFrame) {
    rippleLastTime = 0
    rippleFrame = requestAnimationFrame(renderRipple)
  }
}

function onRippleClick(event: PointerEvent): void {
  if (!effects.value || event.pointerType !== 'mouse' || event.button !== 0) return
  spawnRipple(event.clientX, event.clientY)
}

function renderRipple(timestamp: number): void {
  rippleFrame = 0
  const canvas = rippleCanvas.value
  const ctx = rippleCtx
  if (!canvas || !ctx) return
  const dt = rippleLastTime ? Math.min(40, timestamp - rippleLastTime) : 16.7
  rippleLastTime = timestamp
  ctx.clearRect(0, 0, window.innerWidth, window.innerHeight)
  ctx.globalCompositeOperation = theme.value === 'light' ? 'source-over' : 'lighter'

  const alive: RippleWave[] = []
  for (const wave of rippleWaves) {
    wave.age += dt
    if (wave.age >= wave.maxAge) continue
    if (wave.age < wave.delay) {
      alive.push(wave)
      continue
    }
    const progress = (wave.age - wave.delay) / (wave.maxAge - wave.delay)
    const ease = 1 - Math.pow(1 - progress, 2.2)
    const radius = 5 + ease * wave.maxRadius
    const alpha = wave.alpha * Math.pow(1 - progress, 1.7)
    ctx.strokeStyle = `rgba(${wave.color}, ${alpha.toFixed(3)})`
    ctx.lineWidth = wave.width * (1 - progress * 0.35)
    ctx.beginPath()
    ctx.arc(wave.x, wave.y, radius, 0, Math.PI * 2)
    ctx.stroke()
    alive.push(wave)
  }
  rippleWaves = alive

  if (alive.length) {
    rippleFrame = requestAnimationFrame(renderRipple)
  } else {
    rippleLastTime = 0
  }
}

function clearRipples(): void {
  rippleWaves = []
  rippleLastTime = 0
  if (rippleFrame) {
    cancelAnimationFrame(rippleFrame)
    rippleFrame = 0
  }
  rippleCtx?.clearRect(0, 0, window.innerWidth, window.innerHeight)
}

function setupRipple(): void {
  const canvas = rippleCanvas.value
  if (!canvas) return
  rippleCtx = canvas.getContext('2d')
  if (!rippleCtx) return
  resizeRipple()
  window.addEventListener('resize', resizeRipple)
  window.addEventListener('pointerdown', onRippleClick, { passive: true })
}

function teardownRipple(): void {
  window.removeEventListener('resize', resizeRipple)
  window.removeEventListener('pointerdown', onRippleClick)
  clearRipples()
  rippleCtx = null
}

watch(effects, (value) => {
  if (!value) {
    clearTrail()
    clearRipples()
  }
  try {
    localStorage.setItem(EFFECTS_KEY, value ? '1' : '0')
  } catch {
    // 忽略隐私模式下的存储异常
  }
})

watch(theme, (value) => {
  try {
    localStorage.setItem(THEME_KEY, value)
  } catch {
    // 忽略隐私模式下的存储异常
  }
})

watch(fontSize, (value) => {
  try {
    localStorage.setItem(FONT_KEY, value)
  } catch {
    // 忽略隐私模式下的存储异常
  }
})

watch(active, (value, previous) => {
  if (value === 'form') formVisited.value = true
  if (value !== previous) {
    searchText.value = ''
    searchQuery.value = ''
  }
})

watch(tasks, saveTasks, { deep: true })

onMounted(() => {
  loadTasks()
  try {
    effects.value = localStorage.getItem(EFFECTS_KEY) === '1'
  } catch {
    effects.value = false
  }
  window.addEventListener('keydown', onGlobalKey)
  setupTrail()
  setupRipple()
  botStatusStore.start()
  timer = window.setInterval(() => {
    now.value = new Date()
  }, 30_000)
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
  if (toastTimer) window.clearTimeout(toastTimer)
  window.removeEventListener('keydown', onGlobalKey)
  teardownTrail()
  teardownRipple()
  botStatusStore.stop()
})
</script>

<template>
  <div
    class="wb-stage"
    :class="{
      'wb-rail-collapsed': railCollapsed,
      'wb-light': theme === 'light',
      'wb-font-large': fontSize === 'large',
      'wb-font-xl': fontSize === 'xlarge',
    }"
  >
    <div class="bg" aria-hidden="true"></div>
    <div class="vignette" aria-hidden="true"></div>
    <canvas ref="rippleCanvas" class="ripples" aria-hidden="true"></canvas>
    <canvas ref="trailCanvas" class="trail" aria-hidden="true"></canvas>

    <div class="wb-shell">
      <WorkbenchRail
        v-if="!railCollapsed"
        v-model:active="active"
        v-model:effects="effects"
        v-model:fontSize="fontSize"
        v-model:theme="theme"
      />

      <main class="wb-main" :class="{ compact: showBotChip }">
        <header class="topbar" :class="{ 'has-status': showBotChip }">
          <div class="topbar-lead">
            <div class="crumb">
              <span>工作台</span>
              <i aria-hidden="true">/</i>
              <strong>{{ current.title }}</strong>
            </div>
            <BotStatusChip v-if="showBotChip" @open="active = 'tasks'" />
            <div v-if="active === 'monitor'" class="page-status-chips">
              <span
                class="page-status"
                :class="!monitorModuleRef?.modelText || monitorModelText.includes('读取') ? 'muted' : monitorModelText.includes('未启用') ? 'warn' : 'ok'"
              >
                <i aria-hidden="true"></i>{{ monitorModelText }}
              </span>
              <span class="page-status-meta">{{ monitorMatchMeta }}</span>
            </div>
            <div v-else-if="active === 'form'" class="page-status-chips">
              <span class="page-status" :class="formHealthClass" :title="formModuleRef?.health?.error || ''">
                <i aria-hidden="true"></i>{{ formHealthText }}
              </span>
              <span class="page-status-meta">17 张模板 · 多模板拆分 · 本机保存</span>
            </div>
          </div>

          <div class="top-actions">
            <button
              type="button"
              class="wb-icon-btn"
              :aria-pressed="railCollapsed"
              :aria-label="railCollapsed ? '展开导航' : '收起导航'"
              :title="railCollapsed ? '展开导航' : '收起导航'"
              @click="railCollapsed = !railCollapsed"
            >
              <WbIcon name="grid" :size="13" />
            </button>
            <button type="button" class="wb-back" title="返回开屏" @click="backToWelcome">
              <WbIcon name="back" :size="13" />
              <span>返回开屏</span>
            </button>
            <div class="search" :class="{ 'is-searching': searching }">
              <WbIcon name="search" :size="14" />
              <input
                ref="searchInput"
                v-model="searchText"
                type="text"
                :placeholder="searchPlaceholder"
                :aria-label="searchPlaceholder"
                @keydown.enter.prevent="submitSearch"
                @keydown.esc="clearSearch"
              />
              <button type="button" class="search-btn" aria-label="搜索" title="搜索" @click="submitSearch">
                搜索
              </button>
            </div>
            <button type="button" class="orb" aria-label="灵感">
              <WbIcon name="spark" :size="15" />
            </button>
            <span class="avatar-top" aria-label="你">你</span>
          </div>
        </header>

        <section v-if="active === 'tasks'" class="wb-page wb-tasks-page">
          <BotStatusStrip />

          <section class="quick-add glass">
            <div class="qa-plus"><WbIcon name="plus" :size="14" :weight="1.6" /></div>
            <div class="qa-main">
              <input
                ref="quickInput"
                v-model="quick"
                class="qa-input"
                type="text"
                placeholder="添加任务：明天下午 3 点和设计确认字段…"
                aria-label="快速添加任务"
                @keydown.enter.prevent="submitQuick"
              >
              <div class="qa-hint">
                <span>自然语言输入 · 自动识别日期与时间，没有时间就进待安排</span>
                <span v-if="quickLabel" class="qa-parse">· {{ quickLabel }}</span>
              </div>
            </div>
            <div class="qa-chips">
              <button
                v-for="chip in TARGETS"
                :key="chip.key"
                type="button"
                class="qa-chip"
                :class="{ active: target === chip.key }"
                :aria-pressed="target === chip.key"
                @click="target = chip.key"
              >
                {{ chip.label }}
              </button>
            </div>
            <button type="button" class="qa-btn" @click="submitQuick">
              添加<kbd>N</kbd>
            </button>
          </section>

          <div v-if="searching" class="search-summary glass" role="status">
            <WbIcon name="search" :size="12" />
            <span>搜索「{{ searchQuery }}」· 找到 {{ searchHits }} 项任务</span>
            <button type="button" class="mini-btn" @click="clearSearch">清除搜索</button>
          </div>

          <div class="task-main">
            <section
              class="panel glass timeline-panel"
              :class="{ 'drop-target': dropActive }"
              aria-label="今日日程"
              @dragover="onTimelineDragOver"
              @dragleave="onTimelineDragLeave"
              @drop="onTimelineDrop"
            >
              <div class="panel-head">
                <div>
                  <div class="panel-title">今日日程</div>
                  <div class="panel-sub">today · {{ pad2(now.getMonth() + 1) }}.{{ pad2(now.getDate()) }}</div>
                </div>
                <span class="chip plain"><i aria-hidden="true"></i>任务保存在本机</span>
              </div>

              <div class="timeline">
                <div v-if="visibleDayTasks.length === 0" class="empty-state">
                  <span class="empty-dot" aria-hidden="true"></span>
                  <span v-if="searching">没有匹配「{{ searchQuery }}」的日程。</span>
                  <span v-else>今天还没有日程。用上面的快捷添加安排第一件事，或者把待安排拖到这里。</span>
                </div>
                <div
                  v-for="task in visibleDayTasks"
                  :key="task.id"
                  class="tl-row"
                  :class="{ done: task.done, active: isActive(task), 'drag-source': dragId === task.id }"
                >
                  <div class="tl-time">{{ task.start }}</div>
                  <div class="tl-axis">
                    <button
                      type="button"
                      class="tl-node"
                      :class="{ done: task.done, active: isActive(task) }"
                      :title="task.done ? '标记为未完成' : '标记为已完成'"
                      :aria-label="task.done ? `标记为未完成：${task.title}` : `标记为已完成：${task.title}`"
                      @click="toggleTask(task)"
                    ></button>
                  </div>
                  <div class="tl-content">
                    <div class="tl-top">
                      <span class="tl-title" :title="task.title">{{ task.title }}</span>
                      <span v-if="isActive(task)" class="tl-tag warm">进行中</span>
                      <span v-else-if="task.tag" class="tl-tag">{{ task.tag }}</span>
                      <span v-if="task.done" class="tl-check" aria-hidden="true">✓</span>
                      <div class="tl-actions">
                        <button type="button" class="tl-action" title="编辑任务" @click="openEditor(task)">
                          <span class="tl-action-label">编辑</span>
                          <WbIcon name="pen" :size="17" />
                        </button>
                        <button type="button" class="tl-action" title="移回待安排" @click="unscheduleTask(task.id)">
                          <span class="tl-action-label">移回待安排</span>
                          <WbIcon name="undo" :size="17" />
                        </button>
                        <button type="button" class="tl-action danger" title="删除任务" @click="removeTask(task.id)">
                          <span class="tl-action-label">删除</span>
                          <WbIcon name="trash" :size="17" />
                        </button>
                      </div>
                    </div>
                    <div class="tl-meta">
                      {{ task.start }}<template v-if="task.duration">–{{ endTime(task) }}</template>
                      · {{ task.tag || '任务' }}
                      <template v-if="task.duration"> · {{ formatDuration(task.duration) }}</template>
                    </div>
                    <div v-if="isActive(task)" class="tl-progress">
                      <span :style="{ width: `${taskProgress(task)}%` }"></span>
                    </div>
                  </div>
                </div>
              </div>

              <div v-if="addOpen" class="add-form">
                <input
                  v-model="addTime"
                  type="time"
                  class="wb-input add-time"
                  aria-label="日程开始时间"
                >
                <input
                  ref="addTitleInput"
                  v-model="addTitle"
                  type="text"
                  class="wb-input"
                  placeholder="这件日程叫什么？"
                  aria-label="日程标题"
                  @keydown.enter.prevent="submitTimeline"
                  @keydown.esc="cancelTimeline"
                >
                <button type="button" class="mini-primary" @click="submitTimeline">添加</button>
                <button type="button" class="mini-btn" @click="cancelTimeline">取消</button>
              </div>
              <button v-else type="button" class="add-row" @click="openTimelineAdd">
                <WbIcon name="plus" :size="12" :weight="1.6" />
                <span>添加一项日程</span>
              </button>

              <div class="panel-foot">
                <span>点击圆点标记完成；悬停可删除；待安排可以拖进来</span>
                <span>
                  {{ visibleDayTasks.length }}<template v-if="searching"> / {{ dayTasks.length }}</template> TASKS<template v-if="otherDayCount && !searching"> · 另有 {{ otherDayCount }} 项其它日期</template>
                </span>
              </div>
            </section>

            <div class="task-side">
              <section class="panel glass focus-panel" aria-label="今日概览">
                <div class="panel-head">
                  <div>
                    <div class="panel-title">今日概览</div>
                    <div class="panel-sub">today at a glance</div>
                  </div>
                  <span class="status-chip"><i aria-hidden="true"></i>{{ ratio }}% 完成</span>
                </div>
                <div class="progress-line"><span :style="{ width: `${ratio}%` }"></span></div>
                <div class="task-metrics">
                  <div>
                    <div class="num">{{ doneCount }}</div>
                    <div class="lbl">已完成</div>
                  </div>
                  <div>
                    <div class="num">{{ dayTasks.length }}</div>
                    <div class="lbl">已安排</div>
                  </div>
                  <div>
                    <div class="num">{{ inboxTasks.length }}</div>
                    <div class="lbl">待安排</div>
                  </div>
                </div>
                <div class="next-up">
                  <div class="row-kicker">下一项<template v-if="nextTask"> · {{ nextTask.start }}</template></div>
                  <div class="next-title">
                    {{ nextTask ? nextTask.title : dayTasks.length ? '今天的日程都走完了' : '还没有下一项' }}
                  </div>
                  <div class="next-meta">
                    {{ nextTask ? '按时间轴继续' : dayTasks.length ? '慢一点也没关系' : '在快捷添加里写下第一件事' }}
                  </div>
                </div>
              </section>

              <section class="panel glass inbox-panel" aria-label="待安排">
                <div class="panel-head">
                  <div>
                    <div class="panel-title">待安排</div>
                    <div class="panel-sub">inbox</div>
                  </div>
                  <span class="inbox-count">{{ inboxTasks.length }}</span>
                </div>
                <div class="inbox-list">
                  <div v-if="visibleInboxTasks.length === 0" class="empty-state">
                    <span class="empty-dot" aria-hidden="true"></span>
                    <span v-if="searching">待安排里没有匹配「{{ searchQuery }}」的任务。</span>
                    <span v-else>收件箱是空的。先记下来，稍后再安排。</span>
                  </div>
                  <div
                    v-for="task in visibleInboxTasks"
                    :key="task.id"
                    class="inbox-row"
                    :class="{ dragging: dragId === task.id }"
                    draggable="true"
                    @dragstart="startDrag(task, $event)"
                    @dragend="endDrag"
                  >
                    <span class="inbox-dot" aria-hidden="true"></span>
                    <span class="inbox-title" :title="task.title">{{ task.title }}</span>
                    <button
                      type="button"
                      class="inbox-time"
                      :class="{ 'is-pending': !task.date && !task.start }"
                      :title="inboxTimeHint(task)"
                      @click="openEditor(task, 'start')"
                    >{{ inboxTimeText(task) }}</button>
                    <div class="inbox-actions">
                      <button type="button" class="mini-btn" title="编辑任务" @click="openEditor(task)">
                        <WbIcon name="pen" :size="12" />
                      </button>
                      <button type="button" class="mini-btn" @click="scheduleTask(task)">排期</button>
                      <button type="button" class="mini-btn" title="删除" @click="removeTask(task.id)">
                        <WbIcon name="trash" :size="12" />
                      </button>
                    </div>
                  </div>
                </div>
                <div v-if="inboxOpen" class="inbox-capture">
                  <WbIcon name="plus" :size="11" :weight="1.6" />
                  <input
                    ref="inboxInput"
                    v-model="inboxText"
                    class="inbox-input"
                    type="text"
                    placeholder="把想到的事先放进来"
                    aria-label="记到待安排"
                    @keydown.enter.prevent="submitInbox"
                    @keydown.esc="closeInbox"
                  >
                  <button type="button" class="mini-btn" @click="submitInbox">收下</button>
                  <button type="button" class="mini-btn" title="关闭" @click="closeInbox">×</button>
                </div>
                <button v-else type="button" class="inbox-add" @click="openInbox">
                  <WbIcon name="plus" :size="11" :weight="1.6" />
                  <span>把想到的先放进来</span>
                  <kbd>I</kbd>
                </button>
              </section>
            </div>
          </div>

          <div class="footline">
            <span>今天只做三件事，剩下的交给明天。</span>
            <span>workbench / local</span>
          </div>
        </section>

        <section v-else-if="active === 'monitor'" class="wb-page wb-monitor-wrap">
          <MonitorModule ref="monitorModuleRef" :initial-tab="initialMonitorTab" @open-form="active = 'form'" />
        </section>

        <section v-else-if="active !== 'form'" class="wb-page">
          <section class="hero">
            <div class="hero-row">
              <div style="min-width: 0">
                <div class="eyebrow">{{ current.eyebrow }}</div>
                <h1>{{ current.title }}</h1>
                <p>{{ current.sub }}</p>
              </div>
              <div class="hero-badge">
                <span class="chip plain"><i aria-hidden="true"></i>菜单复现 · 占位页面</span>
              </div>
            </div>
          </section>

          <section class="panel glass placeholder-panel">
            <div class="panel-head">
              <div>
                <div class="panel-title">{{ current.title }}</div>
                <div class="panel-sub">placeholder</div>
              </div>
              <span class="chip plain"><i aria-hidden="true"></i>待接入</span>
            </div>
            <div class="empty-state">
              <span class="empty-dot" aria-hidden="true"></span>
              <span>这个页面只用于演示左侧菜单的选中与切换；真实内容可以在这里接入。</span>
            </div>
            <div class="panel-foot">
              <span>← 在左侧菜单切换页面</span>
              <span>workbench / menu</span>
            </div>
          </section>
        </section>

        <!-- 首次进入后保持挂载，切换左侧菜单再回来不会丢掉上传与识别结果。 -->
        <section v-if="formVisited" v-show="active === 'form'" class="wb-page wb-form-wrap">
          <FormModule ref="formModuleRef" :initial-tab="initialFormTab" />
        </section>
      </main>
    </div>

    <div v-if="editing" class="wb-modal-scrim" @mousedown.self="closeEditor">
      <div class="wb-modal glass" role="dialog" aria-modal="true" aria-label="编辑任务" @keydown.esc="closeEditor">
        <div class="panel-head">
          <div>
            <div class="panel-title">编辑任务</div>
            <div class="panel-sub">task · local</div>
          </div>
          <span class="chip plain"><i aria-hidden="true"></i>保存在本机</span>
        </div>
        <div class="edit-grid">
          <label class="edit-field wide">
            <span>标题 *</span>
            <input
              ref="editTitleInput"
              v-model="editTitle"
              class="wb-input"
              type="text"
              placeholder="这件任务叫什么？"
              @keydown.enter.prevent="saveEdit"
            >
          </label>
          <label class="edit-field">
            <span>日期</span>
            <input ref="editDateInput" v-model="editDate" class="wb-input" type="date">
          </label>
          <label class="edit-field">
            <span>开始时间</span>
            <input ref="editStartInput" v-model="editStart" class="wb-input" type="time">
          </label>
          <label class="edit-field">
            <span>时长（分钟）</span>
            <input v-model="editDuration" class="wb-input" type="number" min="0" max="720" placeholder="可留空">
          </label>
          <label class="edit-field">
            <span>标签</span>
            <input v-model="editTag" class="wb-input" type="text" placeholder="如：设计、例会">
          </label>
        </div>
        <div class="edit-hint">日期或时间留空会移回「待安排」；日期和时间都填好才会进入当日时间轴。</div>
        <div class="edit-foot">
          <span>修改只保存在本机浏览器。</span>
          <button type="button" class="mini-btn" @click="closeEditor">取消</button>
          <button type="button" class="mini-primary" @click="saveEdit">保存</button>
        </div>
      </div>
    </div>

    <div v-if="toast" class="wb-toast" role="status" aria-live="polite">{{ toast }}</div>
  </div>
</template>

<style scoped>
.wb-stage {
  position: relative;
  width: 100%;
  height: 100vh;
  overflow: hidden;
  background: #07141f;
  color-scheme: dark;
  color: var(--text);
  font-family: var(--font-ui);
  font-size: max(calc(12px * var(--fs, 1)), var(--fs-floor, 12px));
  line-height: 1.5;
}

.wb-stage.wb-light {
  background: #eaf5fa;
  color-scheme: light;
  color: #0f2938;
}

.trail {
  position: fixed;
  inset: 0;
  z-index: 4;
  pointer-events: none;
}

.ripples {
  position: absolute;
  inset: 0;
  z-index: 1;
  pointer-events: none;
}

.wb-shell {
  position: relative;
  z-index: 2;
  display: flex;
  gap: 20px;
  width: 100%;
  height: 100%;
  padding: 22px;
  min-height: 0;
}

.wb-main {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 22px;
  padding: 4px 8px 0 2px;
}

.wb-main.compact {
  gap: 12px;
}

.wb-page {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 22px;
}

/* ---------- topbar controls (liquid glass) ---------- */
.topbar.has-status {
  height: auto;
  min-height: 40px;
  gap: 12px;
}

.topbar-lead {
  min-width: 0;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.page-status-chips {
  min-width: 0;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.page-status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: rgba(var(--ink-rgb), 0.72);
  font-size: max(calc(12px * var(--fs, 1)), var(--fs-floor, 12px));
  white-space: nowrap;
}

.page-status i {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #1f9d6a;
  box-shadow: 0 0 0 3px rgba(31, 157, 106, 0.14);
}

.page-status.ok,
.page-status.ok i {
  color: #1f9d6a;
}

.page-status.warn,
.page-status.warn i {
  color: #c4891a;
}

.page-status.warn i {
  background: #d4a017;
  box-shadow: 0 0 0 3px rgba(212, 160, 23, 0.14);
}

.page-status.err,
.page-status.err i {
  color: #d14b4b;
}

.page-status.err i {
  background: #d14b4b;
  box-shadow: 0 0 0 3px rgba(209, 75, 75, 0.14);
}

.page-status.muted,
.page-status.muted i {
  color: rgba(var(--ink-rgb), 0.5);
}

.page-status.muted i {
  background: rgba(var(--ink-rgb), 0.35);
  box-shadow: none;
}

.page-status-meta {
  color: rgba(var(--ink-rgb), 0.48);
  font-size: max(calc(12px * var(--fs, 1)), var(--fs-floor, 12px));
  white-space: nowrap;
}

.wb-icon-btn {
  width: 34px;
  height: 34px;
  flex: 0 0 auto;
  display: grid;
  place-items: center;
  border-radius: 11px;
  border: 1px solid rgba(var(--ink-rgb), 0.12);
  background: rgba(var(--ink-rgb), 0.045);
  color: rgba(var(--ink-rgb), 0.7);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
  cursor: pointer;
  font-family: inherit;
}

.wb-icon-btn:hover,
.wb-back:hover {
  background: rgba(var(--ink-rgb), 0.075);
}

.wb-back {
  height: 34px;
  padding: 0 11px;
  display: flex;
  align-items: center;
  gap: 7px;
  border-radius: 11px;
  border: 1px solid rgba(var(--ink-rgb), 0.12);
  background: rgba(var(--ink-rgb), 0.045);
  color: rgba(var(--ink-rgb), 0.7);
  font-family: inherit;
  font-size: max(calc(10px * var(--fs, 1)), var(--fs-floor, 10px));
  letter-spacing: 0.06em;
  white-space: nowrap;
  cursor: pointer;
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
}

.search input {
  flex: 1;
  min-width: 0;
  border: 0;
  outline: none;
  background: none;
  color: rgba(var(--ink-rgb), 0.78);
  font-family: inherit;
  font-size: max(calc(11px * var(--fs, 1)), var(--fs-floor, 11px));
  letter-spacing: 0.03em;
}

.search input::placeholder {
  color: rgba(var(--ink-rgb), 0.42);
}

.search.is-searching {
  border-color: rgba(var(--warm-rgb), 0.34);
}

.search-summary {
  display: flex;
  align-items: center;
  gap: 9px;
  min-height: 36px;
  padding: 0 12px;
  border-radius: 12px;
  color: rgba(var(--ink-rgb), 0.62);
  font-size: max(calc(9.5px * var(--fs, 1)), var(--fs-floor, 9.5px));
  letter-spacing: 0.04em;
}

.search-summary > span {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.search-summary .mini-btn {
  flex: 0 0 auto;
  margin-left: auto;
}

.orb {
  padding: 0;
  cursor: pointer;
}

/* ---------- quick add ---------- */
.qa-input {
  width: 100%;
  border: 0;
  outline: none;
  background: none;
  padding: 0;
  color: rgba(var(--ink-rgb), 0.82);
  font-family: inherit;
  font-size: max(calc(12px * var(--fs, 1)), var(--fs-floor, 12px));
  letter-spacing: 0.03em;
}

.qa-input::placeholder {
  color: rgba(var(--ink-rgb), 0.34);
}

.qa-chip {
  background: none;
  font-family: inherit;
  cursor: pointer;
}

.qa-parse {
  margin-left: 6px;
  color: rgba(var(--warm-rgb), 0.72);
  letter-spacing: 0.04em;
}

/* ---------- task page ---------- */
.task-side {
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-height: 0;
  height: 100%;
}

.inbox-panel {
  flex: 1;
  min-height: 0;
}

.timeline {
  overflow: auto;
}

.tl-content {
  position: relative;
  padding-right: 174px;
}

.tl-node {
  padding: 0;
  cursor: pointer;
}

.tl-actions {
  position: absolute;
  top: 50%;
  right: 0;
  z-index: 2;
  display: flex;
  align-items: stretch;
  gap: 2px;
  transform: translateY(-50%);
  padding: 2px;
  border-radius: 10px;
  border: 1px solid rgba(var(--ink-rgb), 0.08);
  background: rgba(var(--ink-rgb), 0.025);
  opacity: 0;
  transition: opacity 0.15s ease;
}

.tl-row:hover .tl-actions,
.tl-row.active .tl-actions,
.tl-row:focus-within .tl-actions {
  opacity: 1;
}

.tl-action {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  min-width: 48px;
  padding: 3px 5px 2px;
  border: 0;
  border-radius: 7px;
  background: none;
  color: rgba(var(--ink-rgb), 0.5);
  font-family: inherit;
  cursor: pointer;
}

.tl-action-label {
  font-size: 10.5px;
  line-height: 1;
  letter-spacing: 0.01em;
  white-space: nowrap;
  color: rgba(var(--ink-rgb), 0.5);
}

.tl-action:hover {
  background: rgba(var(--ink-rgb), 0.06);
  color: rgba(var(--ink-rgb), 0.85);
}

.tl-action:hover .tl-action-label {
  color: rgba(var(--ink-rgb), 0.72);
}

.tl-action.danger:hover {
  color: rgba(var(--danger-rgb), 0.95);
}

.tl-action.danger:hover .tl-action-label {
  color: rgba(var(--danger-rgb), 0.9);
}

.tl-action:nth-child(2) {
  min-width: 62px;
}

.add-row {
  font-family: inherit;
  cursor: pointer;
}

.add-row:hover {
  color: rgba(var(--ink-rgb), 0.62);
  border-color: rgba(var(--ink-rgb), 0.24);
}

.inbox-add {
  font-family: inherit;
  cursor: pointer;
}

.timeline-panel {
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}

.timeline-panel.drop-target {
  border-color: rgba(var(--warm-rgb), 0.5);
  box-shadow:
    inset 0 0 0 1px rgba(var(--warm-rgb), 0.18),
    0 0 26px rgba(var(--warm-rgb), 0.08);
}

.timeline-panel.drop-target .timeline {
  background: linear-gradient(180deg, rgba(var(--warm-rgb), 0.05), transparent 40%);
}

.tl-row.active .tl-node {
  background: rgba(var(--warm-rgb), 0.92);
  border-color: rgba(255, 246, 226, 0.9);
  box-shadow: 0 0 12px rgba(var(--warm-rgb), 0.5);
}

.tl-row.drag-source {
  opacity: 0.55;
}

.inbox-row {
  cursor: grab;
  transition: background 0.15s ease, opacity 0.15s ease;
}

.inbox-panel {
  padding-top: 12px;
  padding-bottom: 12px;
}

.inbox-panel .panel-head {
  padding-bottom: 9px;
}

.inbox-panel .inbox-list {
  flex: 1;
  min-height: 0;
  padding-top: 1px;
  overflow-y: auto;
  scrollbar-width: thin;
  scrollbar-color: rgba(var(--ink-rgb), 0.18) transparent;
}

.inbox-panel .inbox-list::-webkit-scrollbar {
  width: 4px;
}

.inbox-panel .inbox-list::-webkit-scrollbar-thumb {
  border-radius: 4px;
  background: rgba(var(--ink-rgb), 0.18);
}

.inbox-panel .inbox-list::-webkit-scrollbar-track {
  background: transparent;
}

.inbox-panel .empty-state {
  padding: 10px 4px;
}

.inbox-panel .inbox-row {
  padding: 4px 0;
}

.inbox-actions .mini-btn {
  height: 24px;
  padding: 0 8px;
  border-radius: 7px;
}

.inbox-add,
.inbox-capture {
  flex: 0 0 auto;
  height: 28px;
}

.inbox-add {
  margin-top: 3px;
}

.inbox-row:hover {
  background: rgba(var(--ink-rgb), 0.025);
}

.inbox-row.dragging {
  opacity: 0.4;
  cursor: grabbing;
}

.inbox-title {
  flex: 0 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.inbox-time {
  flex: 0 0 auto;
  padding: 1px 7px;
  border-radius: 999px;
  border: 1px solid rgba(var(--ink-rgb), 0.1);
  background: rgba(var(--ink-rgb), 0.03);
  color: rgba(var(--ink-rgb), 0.56);
  font-family: inherit;
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  line-height: 1.5;
  letter-spacing: 0.02em;
  white-space: nowrap;
  cursor: pointer;
}

.inbox-time.is-pending {
  border-style: dashed;
  border-color: rgba(var(--ink-rgb), 0.16);
  color: rgba(var(--ink-rgb), 0.5);
}

.inbox-time:hover {
  border-color: rgba(var(--warm-rgb), 0.42);
  color: rgba(var(--warm-rgb), 0.86);
}

.inbox-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-left: auto;
  opacity: 0;
  transition: opacity 0.15s ease;
}

.inbox-row:hover .inbox-actions,
.inbox-row:focus-within .inbox-actions {
  opacity: 1;
}

.inbox-capture {
  height: 28px;
  margin-top: 3px;
  padding: 0 8px 0 10px;
  display: flex;
  align-items: center;
  gap: 7px;
  border-radius: 8px;
  border: 1px solid rgba(var(--warm-rgb), 0.3);
  background: rgba(var(--ink-rgb), 0.025);
  color: rgba(var(--ink-rgb), 0.5);
}

.inbox-input {
  flex: 1;
  min-width: 0;
  height: 100%;
  padding: 0;
  border: 0;
  outline: none;
  background: none;
  color: rgba(var(--ink-rgb), 0.78);
  font-family: inherit;
  font-size: max(calc(9.5px * var(--fs, 1)), var(--fs-floor, 9.5px));
  letter-spacing: 0.03em;
}

.inbox-input::placeholder {
  color: rgba(var(--ink-rgb), 0.3);
}

.add-form {
  height: 32px;
  margin-top: 9px;
  display: flex;
  align-items: center;
  gap: 6px;
}

.add-form .wb-input {
  height: 32px;
}

.add-form .add-time {
  flex: 0 0 92px;
  width: 92px;
}

.wb-input {
  min-width: 0;
  height: 34px;
  padding: 0 10px;
  border-radius: 9px;
  border: 1px solid rgba(var(--ink-rgb), 0.14);
  background: rgba(var(--ink-rgb), 0.035);
  color: rgba(var(--ink-rgb), 0.82);
  font-family: inherit;
  font-size: max(calc(10px * var(--fs, 1)), var(--fs-floor, 10px));
  letter-spacing: 0.03em;
  outline: none;
}

.wb-input::placeholder {
  color: rgba(var(--ink-rgb), 0.3);
}

.wb-input:focus {
  border-color: rgba(var(--warm-rgb), 0.5);
  box-shadow: 0 0 0 3px rgba(var(--warm-rgb), 0.08);
}

.mini-btn {
  height: 22px;
  padding: 0 7px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 3px;
  border-radius: 6px;
  border: 1px solid rgba(var(--ink-rgb), 0.12);
  background: rgba(var(--ink-rgb), 0.035);
  color: rgba(var(--ink-rgb), 0.5);
  font-family: inherit;
  font-size: max(calc(7.5px * var(--fs, 1)), var(--fs-floor, 7.5px));
  letter-spacing: 0.04em;
  cursor: pointer;
  white-space: nowrap;
}

.mini-btn:hover {
  border-color: rgba(var(--warm-rgb), 0.3);
  color: rgba(var(--warm-rgb), 0.82);
}

.mini-primary {
  height: 26px;
  padding: 0 12px;
  border-radius: 7px;
  border: 1px solid rgba(var(--warm-rgb), 0.38);
  background: rgba(var(--warm-rgb), 0.16);
  color: rgba(var(--warm-rgb), 0.92);
  font-family: inherit;
  font-size: max(calc(8.5px * var(--fs, 1)), var(--fs-floor, 8.5px));
  letter-spacing: 0.04em;
  cursor: pointer;
  white-space: nowrap;
}

.mini-primary:hover {
  background: rgba(var(--warm-rgb), 0.24);
}

/* ---------- 编辑任务弹层 ---------- */
.wb-modal-scrim {
  position: fixed;
  inset: 0;
  z-index: 60;
  display: grid;
  place-items: center;
  padding: 24px;
  background: rgba(3, 12, 20, 0.56);
  backdrop-filter: blur(7px);
  -webkit-backdrop-filter: blur(7px);
}

.wb-modal {
  width: min(560px, 100%);
  padding: 20px 22px;
  border-radius: 18px;
  background:
    linear-gradient(135deg, rgba(var(--ink-rgb), 0.06), rgba(var(--ink-rgb), 0.02)),
    rgba(8, 22, 32, 0.82);
  box-shadow: 0 30px 80px rgba(0, 6, 12, 0.55);
}

.wb-stage.wb-light .wb-modal {
  background:
    linear-gradient(135deg, rgba(255, 255, 255, 0.72), rgba(255, 255, 255, 0.5)),
    rgba(240, 249, 253, 0.9);
}

.edit-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px 12px;
  margin-top: 14px;
}

.edit-field {
  display: flex;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
  color: rgba(var(--ink-rgb), 0.42);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.06em;
}

.edit-field.wide {
  grid-column: 1 / -1;
}

.edit-hint {
  margin-top: 12px;
  color: rgba(var(--ink-rgb), 0.32);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  line-height: 1.7;
  letter-spacing: 0.03em;
}

.edit-foot {
  margin-top: 16px;
  display: flex;
  align-items: center;
  gap: 8px;
}

.edit-foot > span {
  margin-right: auto;
  color: rgba(var(--ink-rgb), 0.28);
  font-size: max(calc(7.5px * var(--fs, 1)), var(--fs-floor, 7.5px));
  letter-spacing: 0.04em;
}

.edit-foot .mini-btn,
.edit-foot .mini-primary {
  height: 30px;
  min-width: 54px;
}

/* ---------- 本机提示 ---------- */
.wb-toast {
  position: fixed;
  left: 50%;
  top: 22px;
  z-index: 70;
  transform: translateX(-50%);
  padding: 8px 16px;
  border-radius: 999px;
  border: 1px solid rgba(var(--warm-rgb), 0.24);
  background: rgba(5, 18, 27, 0.82);
  color: rgba(242, 236, 222, 0.9);
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
  letter-spacing: 0.05em;
  box-shadow: 0 14px 40px rgba(0, 6, 12, 0.4);
  pointer-events: none;
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
}

.wb-stage.wb-light .wb-toast {
  background: rgba(255, 255, 255, 0.9);
  color: rgba(15, 41, 56, 0.82);
  border-color: rgba(15, 41, 56, 0.12);
}

.core-arrow {
  display: inline-flex;
  align-items: center;
}

.core-card-link {
  width: 100%;
  color: inherit;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
}

.core-card-link:hover {
  background:
    linear-gradient(135deg, rgba(var(--warm-rgb), 0.085), rgba(var(--ink-rgb), 0.035));
  border-color: rgba(var(--warm-rgb), 0.22);
}

.core-card-link:focus-visible {
  outline: 1px solid rgba(var(--warm-rgb), 0.65);
  outline-offset: 3px;
}

.wb-monitor-wrap {
  gap: 0;
}

.wb-form-wrap {
  gap: 0;
}

/* ---------- empty state ---------- */
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 7px;
  padding: 18px 4px;
  color: rgba(var(--ink-rgb), 0.4);
  font-size: max(calc(9.5px * var(--fs, 1)), var(--fs-floor, 9.5px));
  line-height: 1.8;
  letter-spacing: 0.03em;
}

.empty-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  border: 1px solid rgba(var(--warm-rgb), 0.5);
}

/* ---------- placeholder pages ---------- */
.placeholder-panel {
  flex: 1;
  min-height: 0;
}

.placeholder-panel .empty-state {
  flex: 1;
  justify-content: center;
  align-items: center;
  text-align: center;
  gap: 10px;
  color: rgba(var(--ink-rgb), 0.42);
  font-size: max(calc(11px * var(--fs, 1)), var(--fs-floor, 11px));
}

@media (max-width: 1440px) {
  .wb-stage :deep(.rail) {
    width: 236px;
    flex-basis: 236px;
  }

  .wb-stage.wb-font-large :deep(.rail) {
    width: 260px;
    flex-basis: 260px;
  }

  .wb-stage.wb-font-xl :deep(.rail) {
    width: 284px;
    flex-basis: 284px;
  }
}

@media (max-height: 820px) {
  .wb-tasks-page {
    overflow-y: auto;
    padding-right: 2px;
    scrollbar-width: thin;
    scrollbar-color: rgba(var(--ink-rgb), 0.18) transparent;
  }

  .wb-tasks-page::-webkit-scrollbar {
    width: 4px;
  }

  .wb-tasks-page::-webkit-scrollbar-thumb {
    border-radius: 4px;
    background: rgba(var(--ink-rgb), 0.18);
  }

  .wb-tasks-page::-webkit-scrollbar-track {
    background: transparent;
  }

  .wb-tasks-page .task-main {
    flex: 0 0 auto;
    min-height: 420px;
  }
}

@media (hover: none) {
  .inbox-actions,
  .tl-actions {
    opacity: 1;
  }
}

@media (max-width: 640px) {
  .edit-grid {
    grid-template-columns: 1fr;
  }

  .edit-field.wide {
    grid-column: auto;
  }
}
</style>
