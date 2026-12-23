import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { getBotStatus, reconnectBot } from '@/api/botStatus'
import type { BotStatusResponse } from '@/api/botStatus'
import { deriveBotHealth } from '@/utils/botHealth'

const POLL_INTERVAL_MS = 3000
const RECONNECT_FOLLOW_UP_MS = 1400

function detailOf(error: unknown): string {
  const value = error as {
    code?: string
    message?: string
    response?: { status?: number; data?: { error?: string } }
  }
  const status = value?.response?.status
  if (status === 401) return '状态接口需要登录，请重新登录后再查看。'
  if (status === 403) return '当前账号无权查看机器人状态。'
  if (status && status >= 500) return `状态接口返回 ${status}，后端服务可能正在重启。`
  if (value?.code === 'ECONNABORTED') return '状态接口响应超时，请检查后端服务。'
  return value?.response?.data?.error || '无法连接状态接口，请检查后端服务是否运行。'
}

export const useBotStatusStore = defineStore('botStatus', () => {
  const status = ref<BotStatusResponse | null>(null)
  const loading = ref(false)
  const refreshing = ref(false)
  const manualRefreshing = ref(false)
  const error = ref('')
  const lastSuccessAt = ref<number | null>(null)
  const lastAttemptAt = ref<number | null>(null)
  const reconnecting = ref(false)
  const reconnectMessage = ref('')

  let timer: number | undefined
  let running = false
  let inFlight: Promise<void> | null = null

  const health = computed(() => deriveBotHealth(status.value, error.value, loading.value))
  const connection = computed(() => status.value?.connection ?? null)
  const settings = computed(() => status.value?.settings ?? null)
  const lastSuccessText = computed(() => {
    const value = lastSuccessAt.value
    if (!value) return '—'
    const date = new Date(value)
    const pad = (part: number) => String(part).padStart(2, '0')
    return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
  })
  const canReconnect = computed(() => {
    const conn = connection.value
    const settingsValue = settings.value
    if (!conn || !settingsValue || error.value) return false
    if (!settingsValue.enabled || !settingsValue.configured) return false
    return conn.state !== 'ready' && conn.state !== 'connecting' && conn.state !== 'subscribing'
  })

  async function refresh(manual = false): Promise<void> {
    if (inFlight) return inFlight
    if (!status.value) loading.value = true
    refreshing.value = true
    if (manual) manualRefreshing.value = true
    const task = (async () => {
      try {
        const next = await getBotStatus()
        status.value = next
        error.value = ''
        lastSuccessAt.value = Date.now()
        if (next.connection.state === 'ready') reconnectMessage.value = ''
      } catch (cause) {
        error.value = detailOf(cause)
      } finally {
        lastAttemptAt.value = Date.now()
        loading.value = false
        refreshing.value = false
        manualRefreshing.value = false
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

  /** 由工作台页面在挂载时开启，每 3 秒刷新一次，页面隐藏时暂停。 */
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

  async function reconnect(): Promise<void> {
    if (reconnecting.value) return
    reconnecting.value = true
    reconnectMessage.value = ''
    try {
      const next = await reconnectBot()
      if (status.value) status.value = { ...status.value, connection: next }
      error.value = ''
      lastSuccessAt.value = Date.now()
      reconnectMessage.value = '已发起重连，正在等待长连接就绪…'
      window.setTimeout(() => {
        if (running) void refresh()
      }, RECONNECT_FOLLOW_UP_MS)
    } catch (cause) {
      reconnectMessage.value = `重新连接失败：${detailOf(cause)}`
    } finally {
      reconnecting.value = false
    }
  }

  return {
    status,
    loading,
    refreshing,
    manualRefreshing,
    error,
    lastSuccessAt,
    lastAttemptAt,
    reconnecting,
    reconnectMessage,
    health,
    connection,
    settings,
    lastSuccessText,
    canReconnect,
    refresh,
    start,
    stop,
    reconnect,
  }
})
