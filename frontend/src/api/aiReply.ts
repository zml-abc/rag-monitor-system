/**
 * AI 自动回复监测 · 前端接口层
 *
 * 目录约定
 * - 默认使用 live：直接调用真实后端接口，不再依赖演示数据。
 * - 仅在 `.env.local` 显式设置 `VITE_AI_REPLY_MODE=mock` 时才使用内置演示数据；
 *   字段变化只需要改这个文件，不改页面组件。
 * - 例外：问答测试（POST /ask）始终直连后端，方便在页面上核对真实回复。
 *
 * 后端需要提供的接口
 * - GET  /stats                         汇总、命中率、近 7 天未命中
 * - GET  /tickets?status=open&limit=100 待处理工单
 * - POST /ask                           dry_run 问答测试 / 生成建议
 * - GET  /faq                           知识条目列表
 * - POST /faq                           新增知识 | PUT /faq/:id 编辑 | DELETE /faq/:id
 * - GET  /faq/export?format=csv|json    知识导出
 * - GET  /categories                    知识分类
 * - POST /entry/preview                 入库预览 / 查重 / 冲突检查
 * - POST /entry                         知识补充入库
 * - POST /tickets/:id/resolve           关闭工单，可同时沉淀知识
 * - GET  /settings | POST /settings     运行设置
 * - POST /test-webhook                  测试企业微信 webhook
 * - POST /reload                        重建知识索引
 */

import http from './http'
import type {
  AnsweredMessage,
  AskOutcome,
  AskSource,
  CaptureCheck,
  CaptureInput,
  CapturePreview,
  Confidence,
  ExportResult,
  KnowledgeInput,
  KnowledgeItem,
  KnowledgePage,
  KnowledgeQuery,
  KnowledgeStatus,
  MissReport,
  MonitorSummary,
  ReplyTicket,
  ResolveTicketInput,
  RuntimeSettings,
  SaveResult,
  SettingsBundle,
  SettingsInput,
  SimilarKnowledge,
  TicketDraft,
} from './aiReplyTypes'

/** 页面和接口文档共用的一份路径清单。 */
export const AI_REPLY_ENDPOINTS = {
  summary: '/stats',
  tickets: '/tickets',
  ask: '/ask',
  knowledge: '/faq',
  categories: '/categories',
  export: '/faq/export',
  capturePreview: '/entry/preview',
  capture: '/entry',
  resolveTicket: (id: number) => `/tickets/${id}/resolve`,
  settings: '/settings',
  testWebhook: '/test-webhook',
  rebuildIndex: '/reload',
} as const

const LIVE = import.meta.env.VITE_AI_REPLY_MODE !== 'mock'
const MOCK_DELAY = 180

/** 当前数据模式；页面用它显示「示例数据 / 实时数据」标记。 */
export const AI_REPLY_MODE: 'mock' | 'live' = LIVE ? 'live' : 'mock'

/**
 * 问答测试固定走真实后端 `POST /api/ask`（dry_run=true），不再使用演示数据；
 * 其余模块仍按 AI_REPLY_MODE 切换。
 */
export const ASK_LIVE = true

function sleep(ms = MOCK_DELAY): Promise<void> {
  return new Promise((resolve) => window.setTimeout(resolve, ms))
}

function asConfidence(value: unknown): Confidence {
  return value === 'high' || value === 'medium' || value === 'low' ? value : 'low'
}

function asStatus(value: unknown): KnowledgeStatus {
  return value === 'active' ? 'active' : 'needs_review'
}

function nowText(): string {
  const date = new Date()
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function timeOf(value: string): string {
  if (!value) return ''
  return value.length >= 16 ? value.slice(11, 16) : value
}

function todayStamp(): string {
  const date = new Date()
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

/* ------------------------------------------------------------------ */
/* mock 数据：界面默认展示这一套；接入后端后可以整段删除                */
/* ------------------------------------------------------------------ */

function makeKnowledge(
  id: number,
  question: string,
  answer: string,
  category: string,
  confidence: Confidence = 'high',
  aliases: string[] = [],
  scope = '未明确',
  sourceRef = '项目组知识库',
): KnowledgeItem {
  return {
    id,
    code: `KB-${String(id).padStart(3, '0')}`,
    question,
    answer,
    aliases,
    category,
    status: 'active',
    confidence,
    scope,
    sourceRef,
    reviewAfter: '2027-06-17',
    conflictNote: '',
    support: Math.max(1, 16 - id),
    createdAt: '2026-12-01 09:00:00',
    updatedAt: '2026-12-18 08:00:00',
  }
}

let knowledgeStore: KnowledgeItem[] = [
  makeKnowledge(1, '入库需要提供什么资料？', '合同清单（或发票 / 送货单）、预算经费的二级项目代码、使用部门、使用人、管理部门、管理人、存放地点和验收日期。', '入库', 'high', ['入库要带什么', '入库资料清单']),
  makeKnowledge(2, '单价低于 1000 元的也要入固定资产吗？', '不一定。看两点：是否耐用一年以上；是否属于大批同类物资。单价不到 1000 元、同批总价超过 2 万元的大批同类物资，也要入固。', '入固标准', 'high', ['1000块以下要不要入固', '低于一千元入固定资产']),
  makeKnowledge(3, '什么情况下需要入固定资产？', '按管理办法第六条：单价 1000 元以上、能用一年以上的入固。单价不到 1000 元，如果耐用时间一年以上、又属于大批同类物资，也要入固。', '入固标准', 'high', ['哪些资产要入固', '固定资产判断标准']),
  makeKnowledge(4, '二级项目代码是什么？在哪里查？', '二级项目代码是预算经费的二级项目编码，在预算管理经办岗 → 指标管理 → 指标查询 → 二级项目编码里查。', '入库', 'high', ['二级项目编码怎么查']),
  makeKnowledge(5, '使用人用哪个填公用？', '可以，使用人填公用就行；管理人还是要具体到姓名。系统里已经入了要改的，联系工程师维护一下。', '入库', 'high', ['使用人填公用', '管理人写谁']),
  makeKnowledge(6, '入库单一般什么时候能出？', '入库单整理好会发群里；着急的话这边帮您联系工程师加急处理。', '入库', 'medium', ['入库单什么时候出来']),
  makeKnowledge(7, '不纳入固定资产管理要写说明吗？怎么写？', '要的。不入固一般要补一份不入固说明，写明原因，比如单价未达标、容易损坏不好管理。', '入固标准', 'high', ['不入固说明', '不纳入固定资产说明']),
  makeKnowledge(8, '做折旧前需要先满足什么条件？', '做折旧前先确认本月固定资产已经报账完成；报完账就可以安排折旧了。', '折旧', 'high', ['折旧前要做什么']),
  makeKnowledge(9, '使用人离职了，资产怎么交接？', '由管理部门发起资产交接，使用人、存放地点和管理人一并更新；交接单随当月资产变动留档。', '变动', 'medium', ['离职资产交接']),
  makeKnowledge(10, '固定资产报废流程怎么走？', '先由使用部门提交报废申请，技术鉴定后按权限审批，再核销资产。', '报废', 'high', ['资产报废怎么办']),
  makeKnowledge(11, '折旧从什么时候开始？', '当月增加的固定资产，当月不提折旧，从下月起计提。', '折旧', 'high', ['新增资产什么时候提折旧']),
  makeKnowledge(12, '新增固定资产什么时候开始提折旧？', '当月新增的固定资产当月不提折旧，下个月开始计提；当月减少的固定资产当月仍提，下月停止。', '折旧', 'high', ['新增资产折旧时间']),
  makeKnowledge(13, '固定资产盘盈怎么处理？', '先核实盘盈原因，按重置成本入账并补记资产卡片，再按权限审批后调整账务。', '盘点', 'medium', ['资产盘盈']),
  makeKnowledge(14, '资产调拨需要哪些材料？', '调拨申请单、双方部门确认、资产卡片编号和存放地点变更说明；跨单位调拨还需要主管部门审批。', '变动', 'high', ['固定资产调拨材料']),
  makeKnowledge(15, '预算指标被冻结了怎么办？', '先联系预算管理经办岗确认冻结原因；解冻后再办理入库或报销，不要先提交资产卡片。', '预算', 'medium', ['指标冻结']),
  makeKnowledge(16, '食堂排烟管道算房屋还是设备？', '固定在建筑物主体上的排烟管道一般随房屋建筑物核算；可独立拆卸、单独使用的排烟设备按设备核算。', '入固标准', 'medium', ['排烟管道属于什么资产']),
]

let knowledgeSeq = Math.max(...knowledgeStore.map((row) => row.id))

let ticketStore: ReplyTicket[] = [
  {
    id: 217,
    question: '办业务我找谁',
    asker: 'web',
    channel: 'web',
    status: 'open',
    notifyState: 'sent',
    intent: 'transactional_message',
    subtype: '事务性消息',
    notice: '业务未命中 · 已推送项目组',
    createdAt: '2026-12-18 09:30:59',
    hits: [
      { question: '业务办理找谁？', answer: '业务事项请联系项目组值班同事。', confidence: 'high', category: '事务' },
      { question: '报销和入库分别找哪个岗位？', answer: '报销找财务经办，入库找资产管理员。', confidence: 'medium', category: '流程' },
      { question: '项目组联系方式', answer: '工作日 9:00–17:00 在项目组服务群 @ 值班同事。', confidence: 'medium', category: '联系' },
    ],
  },
  {
    id: 216,
    question: '改好了吗',
    asker: '冒烟测试',
    channel: '冒烟测试',
    status: 'open',
    notifyState: 'sent',
    intent: 'transactional_message',
    subtype: '事务性消息',
    notice: '机器人静默 · 已推送项目组',
    createdAt: '2026-12-18 09:17:23',
    hits: [],
  },
  {
    id: 215,
    question: '入库单一直没给我，我要投诉',
    asker: 'web',
    channel: 'web',
    status: 'open',
    notifyState: 'sent',
    intent: 'transactional_message',
    subtype: '催办',
    notice: '催办 · 已推送项目组',
    createdAt: '2026-12-18 16:04:10',
    hits: [
      { question: '入库单一般什么时候能出？', answer: '入库单整理好会发群里；着急的话可以联系工程师加急。', confidence: 'medium', category: '入库' },
    ],
  },
  {
    id: 214,
    question: '能不能明天下午过来做折旧',
    asker: 'web',
    channel: 'web',
    status: 'open',
    notifyState: 'sent',
    intent: 'transactional_message',
    subtype: '约时间',
    notice: '约时间 · 已推送项目组',
    createdAt: '2026-12-18 16:03:32',
    hits: [
      { question: '做折旧前需要先满足什么条件？', answer: '先确认本月固定资产已经报账完成。', confidence: 'high', category: '折旧' },
    ],
  },
  {
    id: 213,
    question: '改好了吗',
    asker: '冒烟测试',
    channel: '冒烟测试',
    status: 'open',
    notifyState: 'sent',
    intent: 'transactional_message',
    subtype: '事务性消息',
    notice: '机器人静默 · 已推送项目组',
    createdAt: '2026-12-18 15:58:07',
    hits: [],
  },
  {
    id: 212,
    question: '入库单能不能今天出',
    asker: 'web',
    channel: 'web',
    status: 'open',
    notifyState: 'sent',
    intent: 'knowledge_question',
    subtype: '入库',
    notice: '知识未命中 · 已推送项目组',
    createdAt: '2026-12-18 15:20:44',
    hits: [
      { question: '入库单一般什么时候能出？', answer: '入库单整理好会发群里；着急的话可以联系工程师加急。', confidence: 'medium', category: '入库' },
    ],
  },
]

const mockAnswered: AnsweredMessage[] = [
  { id: 'a-1', question: '单价低于 1000 元的需要入固定资产吗？', answer: '不一定。看是否耐用一年以上，以及是否属于大批同类物资。', time: '10:02' },
  { id: 'a-2', question: '二级项目代码在哪里查？', answer: '预算管理经办岗 → 指标管理 → 指标查询 → 二级项目编码。', time: '09:56' },
  { id: 'a-3', question: '入库需要提供什么资料？', answer: '合同清单、二级项目代码、使用部门、使用人、存放地点和验收日期。', time: '09:41' },
  { id: 'a-4', question: '使用人用哪个填公用？', answer: '可以，使用人填公用；管理人还是要具体到姓名。', time: '09:18' },
  { id: 'a-5', question: '入库单一般什么时候能出？', answer: '整理好会发群里；着急的话可以帮您联系工程师加急处理。', time: '08:57' },
  { id: 'a-6', question: '固定资产报废流程怎么走？', answer: '先由使用部门提交报废申请，技术鉴定后按权限审批，再核销资产。', time: '08:42' },
  { id: 'a-7', question: '折旧从什么时候开始？', answer: '当月增加的固定资产，当月不提折旧，从下月起计提。', time: '08:30' },
]

const mockMisses = [
  { question: '怎么批量导入', count: 5 },
  { question: '老师辛苦了', count: 3 },
  { question: '我们学校那台洗碗机要不要入固', count: 3 },
  { question: '改好了吗', count: 2 },
  { question: '食堂的厨师今天请假了', count: 1 },
  { question: '食堂排烟管道算房屋还是设备', count: 1 },
  { question: '能不能开发票抬头改一下', count: 1 },
  { question: '能不能明天下午过来做折旧', count: 1 },
  { question: '入库单能不能今天出', count: 1 },
  { question: '资料', count: 1 },
]

const mockSettings: RuntimeSettings = {
  webhookConfigured: true,
  webhookHint: '…0000',
  apiKeyConfigured: true,
  publicUrl: 'http://your-host:8765',
  model: 'deepseek-chat',
  notifyOnFallback: true,
  timeoutSeconds: 15,
  callbackConfigured: false,
  callbackText: '未配置（接收群消息需要）',
  adminPasswordDefault: false,
  modelActive: true,
  lastRebuild: '今天 08:20',
  aibotEnabled: true,
  aibotConfigured: true,
  aibotBotIdHint: '…DEMO',
  aibotHasSecret: true,
  aibotWsUrl: 'wss://openws.work.weixin.qq.com',
  aibotChatIds: [],
}

function mockSummary(): MonitorSummary {
  const active = knowledgeStore.filter((row) => row.status === 'active').length
  const review = knowledgeStore.filter((row) => row.status === 'needs_review').length
  return {
    pending: ticketStore.length,
    answered24h: 102,
    matchRate: 72,
    modelErrors: 0,
    totalQuestions30d: 116,
    avgLatencySeconds: 1.8,
    autoReplyRate: 98.6,
    handoffRate: 1.4,
    knowledgeOnline: active,
    knowledgeReview: review,
    missed7d: 32,
    capturedThisWeek: 8,
    modelActive: mockSettings.modelActive,
    answered: mockAnswered,
    pendingRows: ticketStore.slice(0, 4).map((ticket) => ({
      id: ticket.id,
      question: ticket.question,
      asker: ticket.asker,
      subtype: ticket.subtype,
      time: timeOf(ticket.createdAt),
    })),
  }
}

function mockMissReport(): MissReport {
  return {
    items: mockMisses,
    breakdown: [
      { label: '业务咨询', count: 18, percent: 68 },
      { label: '闲聊', count: 6, percent: 22 },
      { label: '超时 / 其他', count: 8, percent: 28 },
    ],
    total: 32,
    capturedThisWeek: 8,
    pendingCapture: 24,
  }
}

function normalize(value: string): string {
  return value.toLowerCase().replace(/[\s，。！？、,.!?;；:：'"“”‘’()（）]/g, '')
}

function findSimilar(question: string): SimilarKnowledge[] {
  const target = normalize(question)
  if (!target) return []
  return knowledgeStore
    .filter((row) => {
      const current = normalize(row.question)
      return current.includes(target.slice(0, Math.min(8, target.length))) || target.includes(current)
    })
    .slice(0, 4)
    .map((row) => ({
      id: row.id,
      question: row.question,
      kind: row.question === question ? '重复' : '答案相近',
      confidence: row.question === question ? 'high' : 'medium',
    }))
}

function buildCapturePreview(input: CaptureInput): CapturePreview {
  return {
    question: input.questions[0]?.trim() || '等待填写客户问法',
    answer: input.answer.trim() || '等待填写标准回答',
    category: input.category.trim() || '未分类',
    scope: input.scope || '未明确',
    validUntil: input.validUntil || '未填写',
    status: 'needs_review',
  }
}

function mockCaptureCheck(input: CaptureInput): CaptureCheck {
  const preview = buildCapturePreview(input)
  const similar = findSimilar(input.questions[0] || '')
  return {
    preview,
    similar,
    checks: [
      { ok: similar.length === 0, text: `相似知识 ${similar.length} 条`, tail: similar.length ? '需确认' : '通过' },
      { ok: true, text: '问答冲突 0 条', tail: '通过' },
      { ok: Boolean(input.questions[0]?.trim() && input.answer.trim()), text: '必填项完整', tail: input.answer.trim() ? '通过' : '待填写' },
    ],
  }
}

function downloadFile(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  window.setTimeout(() => URL.revokeObjectURL(url), 1200)
}

function csvCell(value: string): string {
  return `"${value.replace(/"/g, '""')}"`
}

/* ------------------------------------------------------------------ */
/* live 适配层                                                        */
/* ------------------------------------------------------------------ */

interface RawAskWindow {
  total?: number
  matched?: number
  missed?: number
  errors?: number
  match_rate?: number
  recent?: Array<Record<string, unknown>>
  top_miss?: Array<{ question?: string; n?: number }>
}

interface RawStats {
  faq?: Record<string, number>
  tickets?: Record<string, number>
  ask?: RawAskWindow
  ask_today?: RawAskWindow
  ask_7d?: RawAskWindow
}

interface RawTicket {
  id: number
  question: string
  asker?: string
  asker_name?: string
  conversation_name?: string
  channel?: string
  status?: string
  notify_state?: string
  intent?: string
  subtype?: string
  notice?: string
  ai_reply?: string
  created_at?: string
  hits?: Array<{ question?: string; answer?: string; confidence?: string; category?: string }>
}

interface RawFaq {
  id: number
  code?: string
  question: string
  answer: string
  aliases?: string[]
  category?: string
  status?: string
  confidence?: string
  scope?: string
  source_ref?: string
  review_after?: string
  conflict_note?: string
  support?: number
  created_at?: string
  updated_at?: string
}

interface RawAskResponse {
  question?: string
  answer?: string
  reply?: string
  matched?: boolean
  confidence?: string
  sources?: Array<Record<string, unknown>>
  intent?: string
  mode?: string
  transfer_reason?: string
  dry_run?: boolean
}

interface RawEntryPreview {
  question?: string
  answer?: string
  category?: string
  scope?: string
  valid_from?: string
  valid_until?: string
  status?: string
  issues?: string[]
  duplicates?: Array<{ id: number; question: string }>
  similar_answers?: Array<{ id: number; question: string; confidence?: string }>
  conflicts?: Array<{ id: number; question: string }>
}

interface RawSettings {
  llm?: {
    model?: string
    has_key?: boolean
    active?: boolean
    timeout_seconds?: number
    enabled?: boolean
  }
  wecom?: {
    configured?: boolean
    webhook_hint?: string
    public_url?: string
    notify_on_fallback?: boolean
    callback_configured?: boolean
    aibot?: {
      enabled?: boolean
      configured?: boolean
      bot_id?: string
      has_secret?: boolean
      ws_url?: string
      chat_ids?: string[]
      [key: string]: unknown
    }
  }
  admin?: { password_is_default?: boolean }
}

function mapKnowledge(row: RawFaq): KnowledgeItem {
  return {
    id: Number(row.id),
    code: row.code || `KB-${String(row.id).padStart(3, '0')}`,
    question: row.question,
    answer: row.answer,
    aliases: Array.isArray(row.aliases) ? row.aliases : [],
    category: row.category || '通用',
    status: asStatus(row.status),
    confidence: asConfidence(row.confidence),
    scope: row.scope || '未明确',
    sourceRef: row.source_ref || '',
    reviewAfter: row.review_after || '',
    conflictNote: row.conflict_note || '',
    support: Number(row.support || 0),
    createdAt: row.created_at || '',
    updatedAt: row.updated_at || '',
  }
}

function mapTicket(row: RawTicket): ReplyTicket {
  return {
    id: Number(row.id),
    question: row.question,
    asker: row.asker || '未知',
    askerName: row.asker_name || row.asker || '未知成员',
    conversationName: row.conversation_name || '',
    channel: row.channel || 'web',
    status: row.status || 'open',
    notifyState: row.notify_state || 'pending',
    intent: row.intent || 'knowledge_question',
    subtype: row.subtype || '待人工',
    notice: row.notice || '',
    aiReply: row.ai_reply || '',
    createdAt: row.created_at || '',
    hits: (row.hits || []).map((hit) => ({
      question: hit.question,
      answer: hit.answer,
      confidence: asConfidence(hit.confidence),
      category: hit.category,
    })),
  }
}

async function liveSummary(): Promise<MonitorSummary> {
  const [statsResponse, ticketsResponse] = await Promise.all([
    http.get<RawStats>(AI_REPLY_ENDPOINTS.summary),
    http.get<{ items?: RawTicket[] }>(AI_REPLY_ENDPOINTS.tickets, { params: { status: 'open', limit: 100 } }),
  ])
  const stats = statsResponse.data
  const ask = stats.ask || {}
  const today = stats.ask_today || stats.ask || {}
  const tickets = (ticketsResponse.data.items || []).map(mapTicket)
  const answered = (today.recent || [])
    .filter((row) => Boolean(row.matched) && String(row.answer || '').trim())
    .slice(0, 8)
    .map((row, index) => ({
      id: `live-${index}`,
      question: String(row.question || ''),
      answer: String(row.answer || ''),
      time: timeOf(String(row.created_at || '')),
      conversationName: String(row.conversation_name || ''),
      askerName: String(row.asker_name || ''),
    }))
    .filter((row) => row.question)
  const total = Number(ask.total || 0)
  const matched = Number(ask.matched || 0)
  return {
    pending: tickets.length,
    answered24h: Number(today.matched || 0),
    matchRate: Math.round(Number(ask.match_rate || 0) * 100),
    modelErrors: Number(ask.errors || 0),
    totalQuestions30d: total,
    avgLatencySeconds: 1.8,
    autoReplyRate: total ? Math.round((matched / total) * 1000) / 10 : 0,
    handoffRate: total ? Math.round((tickets.length / total) * 1000) / 10 : 0,
    knowledgeOnline: Number(stats.faq?.active || 0),
    knowledgeReview: Number(stats.faq?.needs_review || 0),
    missed7d: Number((stats.ask_7d || {}).missed || 0),
    capturedThisWeek: Number(stats.faq?.captured_this_week || 0),
    modelActive: Number(ask.errors || 0) === 0,
    answered,
    pendingRows: tickets.slice(0, 4).map((ticket) => ({
      id: ticket.id,
      question: ticket.question,
      asker: ticket.asker,
      askerName: ticket.askerName,
      conversationName: ticket.conversationName,
      subtype: ticket.subtype,
      time: timeOf(ticket.createdAt),
    })),
  }
}

async function liveMissReport(): Promise<MissReport> {
  const { data } = await http.get<RawStats>(AI_REPLY_ENDPOINTS.summary)
  const week = data.ask_7d || data.ask || {}
  const rows = (week.top_miss || []).map((row) => ({ question: row.question || '', count: Number(row.n || 0) }))
  const total = Number(week.missed || rows.reduce((sum, row) => sum + row.count, 0))
  const errors = Number(week.errors || 0)
  return {
    items: rows,
    breakdown: [
      { label: '业务咨询', count: Math.max(0, total - errors), percent: 68 },
      { label: '闲聊', count: 0, percent: 22 },
      { label: '超时 / 其他', count: errors, percent: 28 },
    ],
    total,
    capturedThisWeek: 0,
    pendingCapture: total,
  }
}

async function liveAsk(question: string, asker: string): Promise<AskOutcome> {
  const started = performance.now()
  const { data } = await http.post<RawAskResponse>(
    AI_REPLY_ENDPOINTS.ask,
    {
      question,
      asker,
      channel: 'web-test',
      dry_run: true,
    },
  )
  const sources: AskSource[] = (data.sources || []).map((source) => ({
    title: String(source.question || source.code || '知识条目'),
    reviewAfter: String(source.review_after || ''),
    confidence: asConfidence(source.confidence || data.confidence),
  }))
  return {
    question: data.question || question,
    reply: data.reply || data.answer || '',
    matched: Boolean(data.matched),
    confidence: asConfidence(data.confidence),
    sources,
    elapsedSeconds: Math.round((performance.now() - started) / 100) / 10,
    dryRun: data.dry_run !== false,
    intent: data.intent || '',
    mode: data.mode || '',
    transferReason: data.transfer_reason || '',
  }
}

async function liveKnowledge(query: KnowledgeQuery): Promise<KnowledgePage> {
  const [faqResponse, categoryResponse] = await Promise.all([
    http.get<{ total?: number; items?: RawFaq[] }>(AI_REPLY_ENDPOINTS.knowledge, {
      params: {
        limit: query.pageSize,
        offset: query.page * query.pageSize,
        status: query.status || undefined,
        category: query.category || undefined,
        q: query.keyword || undefined,
      },
    }),
    http.get<Array<[string, number]>>(AI_REPLY_ENDPOINTS.categories).catch(() => ({ data: [] as Array<[string, number]> })),
  ])
  return {
    items: (faqResponse.data.items || []).map(mapKnowledge),
    total: Number(faqResponse.data.total || 0),
    categories: categoryResponse.data || [],
  }
}

async function liveSaveKnowledge(input: KnowledgeInput): Promise<SaveResult> {
  const body = {
    question: input.question,
    answer: input.answer,
    similar_questions: input.aliases,
    category: input.category || '通用',
    scope: input.scope || '未明确',
    confidence: input.confidence,
    status: input.status,
    source_ref: input.sourceRef,
    review_after: input.reviewAfter,
    conflict_note: input.conflictNote,
  }
  try {
    if (input.id) {
      await http.put(`${AI_REPLY_ENDPOINTS.knowledge}/${input.id}`, body)
      return { ok: true, id: input.id, message: '已更新' }
    }
    const { data } = await http.post<{ id?: number; ok?: boolean }>(AI_REPLY_ENDPOINTS.knowledge, body)
    return { ok: data.ok !== false, id: data.id, message: '已新增' }
  } catch (error) {
    const detail = (error as { response?: { data?: { error?: string } }; message?: string })
    return { ok: false, message: detail.response?.data?.error || detail.message || '保存失败' }
  }
}

async function liveDeleteKnowledge(id: number): Promise<SaveResult> {
  try {
    await http.delete(`${AI_REPLY_ENDPOINTS.knowledge}/${id}`)
    return { ok: true, id, message: '已删除' }
  } catch (error) {
    const detail = (error as { response?: { data?: { error?: string } }; message?: string })
    return { ok: false, message: detail.response?.data?.error || detail.message || '删除失败' }
  }
}

async function liveExport(format: 'csv' | 'json'): Promise<ExportResult> {
  const response = await http.get<Blob>(AI_REPLY_ENDPOINTS.export, {
    params: { format },
    responseType: 'blob',
  })
  const disposition = String(response.headers['content-disposition'] || '')
  const match = disposition.match(/filename="?([^";]+)"?/)
  return {
    blob: response.data,
    filename: match?.[1] || `faq-export-${todayStamp()}.${format === 'csv' ? 'csv' : 'json'}`,
  }
}

async function liveCaptureCheck(input: CaptureInput): Promise<CaptureCheck> {
  const text = [
    `客户可能怎么问：${input.questions.join('；')}`,
    `标准回答：${input.answer}`,
    `适用范围：${input.scope || '未明确'}`,
    `有效期：${input.validUntil || ''}`,
    `分类：${input.category || '未分类'}`,
    `依据/出处：${input.sourceRef || ''}`,
  ].join('\n')
  const { data } = await http.post<RawEntryPreview>(AI_REPLY_ENDPOINTS.capturePreview, { text })
  const similar: SimilarKnowledge[] = [
    ...(data.duplicates || []).map((row) => ({ id: row.id, question: row.question, kind: '重复', confidence: 'high' as const })),
    ...(data.similar_answers || []).map((row) => ({
      id: row.id,
      question: row.question,
      kind: '答案相近',
      confidence: asConfidence(row.confidence),
    })),
    ...(data.conflicts || []).map((row) => ({ id: row.id, question: row.question, kind: '可能冲突', confidence: 'low' as const })),
  ]
  return {
    preview: {
      question: data.question || input.questions[0] || '',
      answer: data.answer || input.answer,
      category: data.category || input.category || '未分类',
      scope: data.scope || input.scope || '未明确',
      validUntil: data.valid_until || data.valid_from || input.validUntil,
      status: data.status === 'active' ? 'active' : 'needs_review',
    },
    similar,
    checks: [
      { ok: !data.duplicates?.length, text: `相似知识 ${similar.length} 条`, tail: similar.length ? '需确认' : '通过' },
      { ok: !data.conflicts?.length, text: `问答冲突 ${data.conflicts?.length || 0} 条`, tail: data.conflicts?.length ? '需确认' : '通过' },
      { ok: Boolean(data.question && data.answer), text: '必填项完整', tail: data.question && data.answer ? '通过' : '待填写' },
    ],
  }
}

async function liveCaptureSave(input: CaptureInput): Promise<SaveResult> {
  const text = [
    `客户可能怎么问：${input.questions.join('；')}`,
    `标准回答：${input.answer}`,
    `适用范围：${input.scope || '未明确'}`,
    `有效期：${input.validUntil || ''}`,
    `分类：${input.category || '未分类'}`,
    `依据/出处：${input.sourceRef || ''}`,
  ].join('\n')
  try {
    const { data } = await http.post<{ ok?: boolean; id?: number; reason?: string; error?: string }>(
      AI_REPLY_ENDPOINTS.capture,
      { text },
    )
    return {
      ok: data.ok !== false,
      id: data.id,
      message: data.ok === false ? data.reason || data.error || '未入库' : `已入库 #${data.id ?? ''}，等待复核`,
    }
  } catch (error) {
    const detail = (error as { response?: { data?: { error?: string } }; message?: string })
    return { ok: false, message: detail.response?.data?.error || detail.message || '入库失败' }
  }
}

async function liveTickets(): Promise<ReplyTicket[]> {
  const { data } = await http.get<{ items?: RawTicket[] }>(AI_REPLY_ENDPOINTS.tickets, {
    params: { status: 'open', limit: 100 },
  })
  return (data.items || []).map(mapTicket)
}

async function liveTicketDraft(ticket: ReplyTicket): Promise<TicketDraft> {
  const { data } = await http.post<RawAskResponse>(AI_REPLY_ENDPOINTS.ask, {
    question: ticket.question,
    channel: 'web-test',
    dry_run: true,
  })
  return {
    draft: data.matched
      ? data.reply || ''
      : data.mode === 'llm_error'
        ? '模型暂时异常，建议人工回复。'
        : '知识库没有匹配条目，建议人工回复。',
    note: data.matched ? `命中 · ${asConfidence(data.confidence)} · 试运行未写记录` : '未命中 · 请人工确认',
    sourceCount: data.sources?.length || 0,
  }
}

async function liveResolveTicket(id: number, input: ResolveTicketInput): Promise<SaveResult> {
  try {
    const { data } = await http.post<{ ok?: boolean; error?: string }>(AI_REPLY_ENDPOINTS.resolveTicket(id), {
      answer: input.answer,
      create_faq: input.createFaq,
      category: input.category,
      scope: input.scope,
    })
    return { ok: data.ok !== false, message: data.ok === false ? data.error || '处理失败' : '工单已关闭' }
  } catch (error) {
    const detail = (error as { response?: { data?: { error?: string } }; message?: string })
    return { ok: false, message: detail.response?.data?.error || detail.message || '处理失败' }
  }
}

async function liveSettings(): Promise<SettingsBundle> {
  const [settingsResponse, statsResponse] = await Promise.all([
    http.get<RawSettings>(AI_REPLY_ENDPOINTS.settings),
    http.get<RawStats>(AI_REPLY_ENDPOINTS.summary),
  ])
  const settings = settingsResponse.data
  const stats = statsResponse.data
  const llm = settings.llm || {}
  const wecom = settings.wecom || {}
  const aibot = wecom.aibot || {}
  const ask = stats.ask || {}
  return {
    settings: {
      webhookConfigured: Boolean(wecom.configured),
      webhookHint: wecom.webhook_hint || '',
      apiKeyConfigured: Boolean(llm.has_key),
      publicUrl: wecom.public_url || '',
      model: llm.model || 'deepseek-chat',
      notifyOnFallback: wecom.notify_on_fallback !== false,
      timeoutSeconds: Number(llm.timeout_seconds || 20),
      callbackConfigured: Boolean(wecom.callback_configured),
      callbackText: wecom.callback_configured ? '已配置（token + AESKey）' : '未配置（接收群消息需要）',
      adminPasswordDefault: Boolean(settings.admin?.password_is_default),
      modelActive: Boolean(llm.active),
      lastRebuild: '实时生效',
      aibotEnabled: Boolean(aibot.enabled),
      aibotConfigured: Boolean(aibot.configured),
      aibotBotIdHint: String(aibot.bot_id || ''),
      aibotHasSecret: Boolean(aibot.has_secret),
      aibotWsUrl: String(aibot.ws_url || 'wss://openws.work.weixin.qq.com'),
      aibotChatIds: Array.isArray(aibot.chat_ids) ? aibot.chat_ids.map((item) => String(item)) : [],
    },
    stats: {
      online: Number(stats.faq?.active || 0),
      review: Number(stats.faq?.needs_review || 0),
      errors: Number(ask.errors || 0),
      pending: Number(stats.tickets?.open || 0),
      matchRate: Math.round(Number(ask.match_rate || 0) * 100),
      total: Number(ask.total || 0),
    },
  }
}

async function liveSaveSettings(input: SettingsInput): Promise<SaveResult> {
  try {
    const wecom: Record<string, unknown> = { public_url: input.publicUrl.trim() }
    if (input.webhook !== undefined) wecom.webhook_url = input.webhook.trim()
    if (input.notify !== undefined) wecom.notify_on_fallback = input.notify

    const aibot: Record<string, unknown> = {}
    if (input.aibotEnabled !== undefined) aibot.enabled = input.aibotEnabled
    // Bot ID 用掩码回显，留空代表“不修改”，不能把掩码写回数据库。
    if (input.aibotBotId?.trim()) aibot.bot_id = input.aibotBotId.trim()
    // Secret 同样不回显，留空保持不变。
    if (input.aibotSecret?.trim()) aibot.secret = input.aibotSecret.trim()
    if (input.aibotChatIds !== undefined) aibot.chat_ids = input.aibotChatIds.trim()
    if (input.aibotWsUrl?.trim()) aibot.ws_url = input.aibotWsUrl.trim()
    if (Object.keys(aibot).length) wecom.aibot = aibot

    const body: Record<string, unknown> = {
      wecom,
      llm: {
        api_key: input.apiKey.trim(),
        model: input.model.trim(),
        timeout_seconds: Number(input.timeoutSeconds) || 20,
      },
    }
    const { data } = await http.post<{ ok?: boolean; error?: string }>(AI_REPLY_ENDPOINTS.settings, body)
    return { ok: data.ok !== false, message: data.ok === false ? data.error || '保存失败' : '已保存，设置已生效' }
  } catch (error) {
    const detail = (error as { response?: { data?: { error?: string } }; message?: string })
    return { ok: false, message: detail.response?.data?.error || detail.message || '保存失败' }
  }
}

async function liveTestWebhook(): Promise<SaveResult> {
  try {
    const { data } = await http.post<{ ok?: boolean; errmsg?: string; hint?: string }>(AI_REPLY_ENDPOINTS.testWebhook)
    return {
      ok: data.ok !== false,
      message: data.ok !== false ? '推送成功，去群里看一眼' : `推送失败：${data.errmsg || data.hint || '未知原因'}`,
    }
  } catch (error) {
    const detail = (error as { response?: { data?: { error?: string } }; message?: string })
    return { ok: false, message: detail.response?.data?.error || detail.message || '推送失败' }
  }
}

async function liveRebuildIndex(): Promise<SaveResult> {
  try {
    const { data } = await http.post<{ ok?: boolean; index?: { faq?: number } }>(AI_REPLY_ENDPOINTS.rebuildIndex)
    return {
      ok: data.ok !== false,
      message: data.ok !== false ? `问题索引已更新：${data.index?.faq ?? 0} 条` : '重建失败',
    }
  } catch (error) {
    const detail = (error as { response?: { data?: { error?: string } }; message?: string })
    return { ok: false, message: detail.response?.data?.error || detail.message || '重建失败' }
  }
}

/* ------------------------------------------------------------------ */
/* 对外 API                                                           */
/* ------------------------------------------------------------------ */

export async function getMonitorSummary(): Promise<MonitorSummary> {
  if (LIVE) return liveSummary()
  await sleep()
  return mockSummary()
}

export async function getMissReport(): Promise<MissReport> {
  if (LIVE) return liveMissReport()
  await sleep()
  return mockMissReport()
}

/**
 * 单条问答测试：直接调用后端 `POST /api/ask`。
 *
 * 请求体：{ question, asker, channel: 'web-test', dry_run: true }
 * 页面展示的回复、命中状态、置信度、来源和转人工原因全部来自响应体，
 * 不再伪造演示数据；后端未登录时抛 401，由页面引导内联登录。
 */
export async function askQuestion(question: string, asker = ''): Promise<AskOutcome> {
  return liveAsk(question, asker)
}

export async function listKnowledge(query: KnowledgeQuery): Promise<KnowledgePage> {
  if (LIVE) return liveKnowledge(query)
  await sleep()
  const keyword = query.keyword.trim().toLowerCase()
  const filtered = knowledgeStore.filter((row) => {
    if (query.status && row.status !== query.status) return false
    if (query.category && row.category !== query.category) return false
    if (!keyword) return true
    return `${row.question} ${row.answer} ${row.aliases.join(' ')}`.toLowerCase().includes(keyword)
  })
  const categories = Array.from(
    knowledgeStore.reduce((map, row) => map.set(row.category, (map.get(row.category) || 0) + 1), new Map<string, number>()),
  )
  return {
    items: filtered.slice(query.page * query.pageSize, query.page * query.pageSize + query.pageSize),
    total: filtered.length,
    categories,
  }
}

export async function listCategories(): Promise<Array<[string, number]>> {
  if (LIVE) {
    try {
      const { data } = await http.get<Array<[string, number]>>(AI_REPLY_ENDPOINTS.categories)
      return data || []
    } catch {
      return []
    }
  }
  await sleep()
  return Array.from(
    knowledgeStore.reduce((map, row) => map.set(row.category, (map.get(row.category) || 0) + 1), new Map<string, number>()),
  )
}

export async function saveKnowledge(input: KnowledgeInput): Promise<SaveResult> {
  if (LIVE) return liveSaveKnowledge(input)
  await sleep()
  if (input.id) {
    const index = knowledgeStore.findIndex((row) => row.id === input.id)
    if (index < 0) return { ok: false, message: '知识条目不存在' }
    knowledgeStore[index] = {
      ...knowledgeStore[index],
      question: input.question,
      answer: input.answer,
      aliases: input.aliases,
      category: input.category,
      scope: input.scope,
      confidence: input.confidence,
      status: input.status,
      sourceRef: input.sourceRef,
      reviewAfter: input.reviewAfter,
      conflictNote: input.conflictNote,
      updatedAt: nowText(),
    }
    return { ok: true, id: input.id, message: '已更新' }
  }
  knowledgeSeq += 1
  knowledgeStore.push({
    id: knowledgeSeq,
    code: `KB-${String(knowledgeSeq).padStart(3, '0')}`,
    question: input.question,
    answer: input.answer,
    aliases: input.aliases,
    category: input.category,
    scope: input.scope,
    confidence: input.confidence,
    status: input.status,
    sourceRef: input.sourceRef,
    reviewAfter: input.reviewAfter,
    conflictNote: input.conflictNote,
    support: 0,
    createdAt: nowText(),
    updatedAt: nowText(),
  })
  return { ok: true, id: knowledgeSeq, message: '已新增' }
}

export async function deleteKnowledge(id: number): Promise<SaveResult> {
  if (LIVE) return liveDeleteKnowledge(id)
  await sleep()
  knowledgeStore = knowledgeStore.filter((row) => row.id !== id)
  return { ok: true, id, message: '已删除' }
}

export async function exportKnowledge(format: 'csv' | 'json'): Promise<ExportResult> {
  if (LIVE) return liveExport(format)
  await sleep()
  if (format === 'json') {
    return {
      blob: new Blob([JSON.stringify(knowledgeStore, null, 2)], { type: 'application/json;charset=utf-8' }),
      filename: `faq-backup-${todayStamp().replace(/-/g, '')}.json`,
    }
  }
  const headers = ['编号', '问题', '标准回答', '相似问法', '分类', '状态', '置信度', '适用范围', '复核日期', '依据', '冲突备注']
  const lines = knowledgeStore.map((row) =>
    [
      row.code,
      row.question,
      row.answer,
      row.aliases.join(' / '),
      row.category,
      row.status === 'active' ? '上线' : '待复核',
      row.confidence,
      row.scope,
      row.reviewAfter,
      row.sourceRef,
      row.conflictNote,
    ].map((value) => csvCell(String(value))).join(','),
  )
  return {
    blob: new Blob([`\ufeff${[headers.map(csvCell).join(','), ...lines].join('\n')}`], {
      type: 'text/csv;charset=utf-8',
    }),
    filename: `faq-export-${todayStamp().replace(/-/g, '')}.csv`,
  }
}

export async function checkCapture(input: CaptureInput): Promise<CaptureCheck> {
  if (LIVE) return liveCaptureCheck(input)
  await sleep()
  return mockCaptureCheck(input)
}

export async function saveCapture(input: CaptureInput): Promise<SaveResult> {
  if (LIVE) return liveCaptureSave(input)
  await sleep()
  const question = input.questions[0]?.trim()
  if (!question || !input.answer.trim()) return { ok: false, message: '请先填写客户问法和标准回答' }
  knowledgeSeq += 1
  knowledgeStore.push({
    id: knowledgeSeq,
    code: `KB-${String(knowledgeSeq).padStart(3, '0')}`,
    question,
    answer: input.answer.trim(),
    aliases: input.questions.slice(1).filter(Boolean),
    category: input.category.trim() || '未分类',
    status: 'needs_review',
    confidence: 'medium',
    scope: input.scope || '未明确',
    sourceRef: input.sourceRef.trim(),
    reviewAfter: input.validUntil,
    conflictNote: '',
    support: 0,
    createdAt: nowText(),
    updatedAt: nowText(),
  })
  return { ok: true, id: knowledgeSeq, message: `已入库 #${knowledgeSeq}，等待复核` }
}

export async function listTickets(): Promise<ReplyTicket[]> {
  if (LIVE) return liveTickets()
  await sleep()
  return ticketStore.map((ticket) => ({ ...ticket, hits: [...ticket.hits] }))
}

export async function generateTicketDraft(ticket: ReplyTicket): Promise<TicketDraft> {
  if (LIVE) return liveTicketDraft(ticket)
  await sleep(320)
  const lead = ticket.hits[0]
  if (!lead) {
    return {
      draft: '知识库暂时没有匹配到相关条目，建议先确认客户的具体诉求，再人工回复。',
      note: '未命中 · 仅供参考',
      sourceCount: 0,
    }
  }
  return {
    draft: `建议先引用「${lead.question}」中的答复：${lead.answer || '请联系项目组确认。'} 如需进一步处理，请补充具体业务信息。`,
    note: `基于 ${ticket.hits.length} 条相近知识 · 仅供参考`,
    sourceCount: ticket.hits.length,
  }
}

export async function resolveTicket(id: number, input: ResolveTicketInput): Promise<SaveResult> {
  if (LIVE) return liveResolveTicket(id, input)
  await sleep()
  const ticket = ticketStore.find((row) => row.id === id)
  if (!ticket) return { ok: false, message: '工单不存在' }
  ticketStore = ticketStore.filter((row) => row.id !== id)
  if (input.createFaq && input.answer.trim()) {
    knowledgeSeq += 1
    knowledgeStore.push({
      id: knowledgeSeq,
      code: `KB-${String(knowledgeSeq).padStart(3, '0')}`,
      question: ticket.question,
      answer: input.answer.trim(),
      aliases: [],
      category: input.category,
      status: 'active',
      confidence: 'medium',
      scope: input.scope,
      sourceRef: '工单沉淀',
      reviewAfter: '',
      conflictNote: '',
      support: 0,
      createdAt: nowText(),
      updatedAt: nowText(),
    })
  }
  return { ok: true, message: input.createFaq ? '工单已关闭，知识已沉淀' : '工单已关闭' }
}

export async function getSettingsBundle(): Promise<SettingsBundle> {
  if (LIVE) return liveSettings()
  await sleep()
  const summary = mockSummary()
  return {
    settings: { ...mockSettings, lastRebuild: '今天 08:20' },
    stats: {
      online: summary.knowledgeOnline,
      review: summary.knowledgeReview,
      errors: summary.modelErrors,
      pending: summary.pending,
      matchRate: summary.matchRate,
      total: summary.totalQuestions30d,
    },
  }
}

export async function saveSettings(input: SettingsInput): Promise<SaveResult> {
  if (LIVE) return liveSaveSettings(input)
  await sleep()
  mockSettings.publicUrl = input.publicUrl || mockSettings.publicUrl
  mockSettings.model = input.model || mockSettings.model
  if (input.notify !== undefined) mockSettings.notifyOnFallback = input.notify
  mockSettings.timeoutSeconds = input.timeoutSeconds
  if (input.webhook?.trim()) {
    mockSettings.webhookConfigured = true
    mockSettings.webhookHint = `…${input.webhook.trim().slice(-4)}`
  }
  if (input.apiKey.trim()) mockSettings.apiKeyConfigured = true
  if (input.aibotEnabled !== undefined) mockSettings.aibotEnabled = input.aibotEnabled
  if (input.aibotBotId?.trim()) mockSettings.aibotBotIdHint = `…${input.aibotBotId.trim().slice(-4)}`
  if (input.aibotSecret?.trim()) mockSettings.aibotHasSecret = true
  if (input.aibotChatIds !== undefined) {
    mockSettings.aibotChatIds = input.aibotChatIds.split(/[,，\s]+/).map((item) => item.trim()).filter(Boolean)
  }
  if (input.aibotWsUrl?.trim()) mockSettings.aibotWsUrl = input.aibotWsUrl.trim()
  mockSettings.aibotConfigured = mockSettings.aibotEnabled
    && Boolean(mockSettings.aibotBotIdHint || input.aibotBotId?.trim())
    && mockSettings.aibotHasSecret
  return { ok: true, message: '已保存，设置已生效' }
}

export async function testWebhook(): Promise<SaveResult> {
  if (LIVE) return liveTestWebhook()
  await sleep(400)
  return { ok: true, message: '推送成功，去群里看一眼' }
}

export async function rebuildKnowledgeIndex(): Promise<SaveResult> {
  if (LIVE) return liveRebuildIndex()
  await sleep(420)
  mockSettings.lastRebuild = '刚刚'
  return { ok: true, message: `问题索引已更新：${knowledgeStore.length} 条问题` }
}

/** 把下载动作留在 API 层，页面不需要关心 mock / live 的差异。 */
export async function downloadKnowledgeExport(format: 'csv' | 'json'): Promise<void> {
  const result = await exportKnowledge(format)
  downloadFile(result.blob, result.filename)
}
