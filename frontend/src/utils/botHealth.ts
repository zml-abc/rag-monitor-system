import type { BotStatusResponse } from '@/api/botStatus'

export type BotTone = 'ok' | 'warn' | 'danger' | 'muted'

export interface BotHealth {
  tone: BotTone
  /** 侧栏和状态徽标上的短文案。 */
  badge: string
  /** 侧栏空间有限时使用的短文案。 */
  shortBadge: string
  /** 详情页的大标题。 */
  title: string
  /** 一句话解释当前状态。 */
  detail: string
  /** 是否处于进行中的连接活动。 */
  pulsing: boolean
}

/**
 * 把后端连接快照归类成可读的健康状态。
 * 只要最近一次状态读取失败，就不把旧快照继续显示为“在线”。
 */
export function deriveBotHealth(
  status: BotStatusResponse | null,
  error = '',
  loading = false,
): BotHealth {
  if (!status) {
    if (error) {
      return {
        tone: 'danger',
        badge: '检测异常',
        shortBadge: '异常',
        title: '机器人状态读取失败',
        detail: '无法连接状态接口，请检查后端服务是否在线。',
        pulsing: false,
      }
    }
    if (loading) {
      return {
        tone: 'muted',
        badge: '检测中',
        shortBadge: '检测中',
        title: '正在检测机器人状态',
        detail: '正在读取企业微信智能机器人长连接状态…',
        pulsing: true,
      }
    }
    return {
      tone: 'muted',
      badge: '待检测',
      shortBadge: '待检',
      title: '等待状态检测',
      detail: '尚未读取机器人状态。',
      pulsing: false,
    }
  }

  if (error) {
    return {
      tone: 'danger',
      badge: '检测异常',
      shortBadge: '异常',
      title: '实时状态检测异常',
      detail: '状态接口读取失败，暂时无法确认机器人连接是否正常。',
      pulsing: false,
    }
  }

  const { settings, connection } = status
  if (!settings.enabled) {
    return {
      tone: 'muted',
      badge: '已停用',
      shortBadge: '已停用',
      title: '机器人已停用',
      detail: '智能机器人未启用，当前不会接收群消息。',
      pulsing: false,
    }
  }
  if (!settings.configured) {
    return {
      tone: 'danger',
      badge: '配置异常',
      shortBadge: '异常',
      title: '机器人配置不完整',
      detail: '缺少机器人凭证或连接地址，无法建立长连接。',
      pulsing: false,
    }
  }

  if (connection.connected && connection.state === 'ready') {
    return {
      tone: 'ok',
      badge: '在线',
      shortBadge: '在线',
      title: '机器人运行正常',
      detail: '企业微信长连接在线，正在实时接收群消息。',
      pulsing: true,
    }
  }

  switch (connection.state) {
    case 'connecting':
      return {
        tone: 'warn',
        badge: '连接中',
        shortBadge: '连接中',
        title: '正在连接企业微信…',
        detail: '正在建立与企微平台的长连接，请稍候。',
        pulsing: true,
      }
    case 'subscribing':
      return {
        tone: 'warn',
        badge: '连接中',
        shortBadge: '连接中',
        title: '正在验证机器人身份…',
        detail: '长连接已建立，正在完成机器人订阅握手。',
        pulsing: true,
      }
    case 'reconnect_wait':
      return {
        tone: 'danger',
        badge: '掉线',
        shortBadge: '掉线',
        title: '机器人已掉线，正在重连',
        detail: connection.last_error || '与企微平台的长连接已中断，系统将自动重连。',
        pulsing: true,
      }
    case 'stopped':
      return {
        tone: 'danger',
        badge: '已停止',
        shortBadge: '已停止',
        title: '机器人长连接已停止',
        detail: connection.last_error || '连接未运行，需要重新连接后才能接收群消息。',
        pulsing: false,
      }
    case 'ready':
      return {
        tone: 'danger',
        badge: '状态异常',
        shortBadge: '异常',
        title: '机器人连接状态异常',
        detail: '后端报告长连接已就绪，但连接标记为未连接，请重新连接。',
        pulsing: false,
      }
    default:
      return {
        tone: 'danger',
        badge: '状态异常',
        shortBadge: '异常',
        title: '机器人连接状态异常',
        detail: connection.state ? `收到未知连接状态：${connection.state}` : '未能读取连接状态。',
        pulsing: false,
      }
  }
}
