import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { getArchiveTaskProgress } from '@/api/archive'
import type { ArchiveFileStats, ArchiveFileTaskView } from '@/api/archive'

const POLL_INTERVAL_MS = 2000

function detailOf(error: unknown): string {
  const value = error as {
    code?: string
    message?: string
    response?: { status?: number; data?: { error?: string } }
  }
  if (value?.code === 'ECONNABORTED') return '任务进度接口响应超时'
  if (value?.response?.status && value.response.status >= 500) {
    return `任务进度接口返回 ${value.response.status}，后端服务可能正在重启`
  }
  return value?.response?.data?.error || '无法读取任务进度，请检查后端服务'
}

export const useBotTaskStore = defineStore('botTasks', () => {
  const active = ref<ArchiveFileTaskView[]>([])
  const recent = ref<ArchiveFileTaskView[]>([])
  const stats = ref<ArchiveFileStats | null>(null)
  const loading = ref(false)
  const refreshing = ref(false)
  const error = ref('')
  const lastSuccessAt = ref<number | null>(null)

  let timer: number | undefined
  let running = false
  let inFlight: Promise<void> | null = null

  const lastSuccessText = computed(() => {
    const value = lastSuccessAt.value
    if (!value) return '—'
    const date = new Date(value)
    const pad = (part: number) => String(part).padStart(2, '0')
    return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
  })

  async function refresh(): Promise<void> {
    if (inFlight) return inFlight
    if (!stats.value) loading.value = true
    refreshing.value = true
    const task = (async () => {
      try {
        const snapshot = await getArchiveTaskProgress()
        active.value = snapshot.active
        recent.value = snapshot.recent
        stats.value = snapshot.stats
        error.value = ''
        lastSuccessAt.value = Date.now()
      } catch (cause) {
        error.value = detailOf(cause)
      } finally {
        loading.value = false
        refreshing.value = false
        inFlight = null
      }
    })()
    inFlight = task
    return task
  }

  function onVisibilityChange(): void {
    if (document.visibilityState === 'visible') void refresh()
  }

  function onFocus(): void {
    void refresh()
  }

  function onOnline(): void {
    void refresh()
  }

  /** 由任务/状态管理顶部的机器人状态条开启：每 2 秒拉取一次任务进度，页面隐藏时暂停。 */
  function start(): void {
    if (running) return
    running = true
    void refresh()
    timer = window.setInterval(() => {
      if (document.visibilityState !== 'hidden') void refresh()
    }, POLL_INTERVAL_MS)
    document.addEventListener('visibilitychange', onVisibilityChange)
    window.addEventListener('focus', onFocus)
    window.addEventListener('online', onOnline)
  }

  function stop(): void {
    if (!running) return
    running = false
    if (timer !== undefined) {
      window.clearInterval(timer)
      timer = undefined
    }
    document.removeEventListener('visibilitychange', onVisibilityChange)
    window.removeEventListener('focus', onFocus)
    window.removeEventListener('online', onOnline)
  }

  return {
    active,
    recent,
    stats,
    loading,
    refreshing,
    error,
    lastSuccessAt,
    lastSuccessText,
    refresh,
    start,
    stop,
  }
})
