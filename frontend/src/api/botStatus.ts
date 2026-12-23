import http from './http'

/** 企业微信智能机器人长连接状态。 */
export interface BotConnection {
  state: string
  connected: boolean
  connected_at: string
  last_inbound_at: string
  last_error: string
  sent_frames: number
  received_frames: number
  reconnects: number
  messages: {
    received: number
    answered: number
    no_match: number
    silent: number
    duplicated: number
    failed: number
    active: number
  }
}

export interface BotSettingsView {
  enabled: boolean
  configured: boolean
  bot_id: string
  has_secret: boolean
  ws_url: string
  chat_ids: string[]
  reply_on_no_match: boolean
  reply_on_error: boolean
  max_concurrent: number
  timeout_seconds: number
  placeholder: string
}

export interface BotStatusResponse {
  ok: boolean
  settings: BotSettingsView
  connection: BotConnection
}

function ensureStatus(data: BotStatusResponse): BotStatusResponse {
  if (!data || typeof data !== 'object' || !data.connection || !data.settings) {
    throw new Error('机器人状态接口返回格式异常')
  }
  return data
}

/** 读取智能机器人长连接的当前状态。 */
export async function getBotStatus(): Promise<BotStatusResponse> {
  const { data } = await http.get<BotStatusResponse>('/wecom/status', { timeout: 8000 })
  return ensureStatus(data)
}

/** 手动触发长连接重启，返回重启后的连接快照。 */
export async function reconnectBot(): Promise<BotConnection> {
  const { data } = await http.post<{ ok?: boolean; connection?: BotConnection }>(
    '/wecom/reconnect',
    undefined,
    { timeout: 15000 },
  )
  if (!data?.connection) throw new Error('重连接口返回格式异常')
  return data.connection
}
