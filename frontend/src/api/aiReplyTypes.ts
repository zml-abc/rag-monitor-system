/**
 * AI 自动回复监测模块的数据契约。
 *
 * 页面只依赖这里的类型，不直接依赖后端字段。接入后端时，只需要在
 * `aiReply.ts` 的 live adapter 中把接口返回值映射成这些类型即可。
 */

export type Confidence = 'high' | 'medium' | 'low'
export type KnowledgeStatus = 'active' | 'needs_review'
export type MonitorTab = 'overview' | 'test' | 'knowledge' | 'capture' | 'reply' | 'files' | 'settings'

export interface AnsweredMessage {
  id: string
  question: string
  answer: string
  time: string
  /** 来源群名（后端从企业微信 groupchat/get 或手工映射解析） */
  conversationName?: string
  /** 展示用发送人姓名（企微 open_userid 已由后端转换为姓名） */
  askerName?: string
}

export interface PendingBrief {
  id: number
  question: string
  asker: string
  /** 展示用发送人姓名（企微来源已由后端从 open_userid 转换） */
  askerName?: string
  subtype: string
  time: string
  /** 来源群名（后端从企业微信 groupchat/get 自动解析） */
  conversationName?: string
}

/** 监测主页顶部 4 个指标 + 右侧功能卡需要的汇总数据。 */
export interface MonitorSummary {
  pending: number
  answered24h: number
  matchRate: number
  modelErrors: number
  totalQuestions30d: number
  avgLatencySeconds: number
  autoReplyRate: number
  handoffRate: number
  knowledgeOnline: number
  knowledgeReview: number
  missed7d: number
  capturedThisWeek: number
  modelActive: boolean
  answered: AnsweredMessage[]
  pendingRows: PendingBrief[]
}

export interface MissItem {
  question: string
  count: number
}

export interface MissBreakdown {
  label: string
  count: number
  percent: number
}

export interface MissReport {
  items: MissItem[]
  breakdown: MissBreakdown[]
  total: number
  capturedThisWeek: number
  pendingCapture: number
}

export interface AskSource {
  title: string
  reviewAfter: string
  confidence: Confidence
}

/** 问答测试的返回，同时用于企业微信回复预览。 */
export interface AskOutcome {
  question: string
  reply: string
  matched: boolean
  confidence: Confidence
  sources: AskSource[]
  elapsedSeconds: number
  dryRun: boolean
  intent: string
  mode: string
  transferReason: string
}

export interface KnowledgeItem {
  id: number
  code: string
  question: string
  answer: string
  aliases: string[]
  category: string
  status: KnowledgeStatus
  confidence: Confidence
  scope: string
  sourceRef: string
  reviewAfter: string
  conflictNote: string
  support: number
  createdAt: string
  updatedAt: string
}

export interface KnowledgeQuery {
  keyword: string
  category: string
  status: string
  page: number
  pageSize: number
}

export interface KnowledgePage {
  items: KnowledgeItem[]
  total: number
  categories: Array<[string, number]>
}

export interface KnowledgeInput {
  id?: number
  question: string
  aliases: string[]
  answer: string
  category: string
  scope: string
  confidence: Confidence
  status: KnowledgeStatus
  sourceRef: string
  reviewAfter: string
  conflictNote: string
}

export interface ExportResult {
  blob: Blob
  filename: string
}

export interface CaptureInput {
  questions: string[]
  answer: string
  scope: string
  validUntil: string
  category: string
  sourceRef: string
}

export interface CapturePreview {
  question: string
  answer: string
  category: string
  scope: string
  validUntil: string
  status: KnowledgeStatus
}

export interface SimilarKnowledge {
  id: number
  question: string
  kind: string
  confidence: Confidence
}

export interface CaptureCheck {
  preview: CapturePreview
  similar: SimilarKnowledge[]
  checks: Array<{ ok: boolean; text: string; tail: string }>
}

export interface SaveResult {
  ok: boolean
  id?: number
  message: string
}

export interface TicketHit {
  question?: string
  answer?: string
  confidence?: Confidence
  category?: string
}

export interface ReplyTicket {
  id: number
  question: string
  asker: string
  /** 展示用发送人姓名（企微来源已由后端从 open_userid 转换） */
  askerName?: string
  channel: string
  status: string
  notifyState: string
  intent: string
  subtype: string
  notice: string
  /** 语义没命中时机器人对客户说的那句友好话术；人工工单里可据此知道客户已收到回复。 */
  aiReply?: string
  /** 来源群名（后端从企业微信 groupchat/get 自动解析；前端不显示群ID） */
  conversationName?: string
  createdAt: string
  hits: TicketHit[]
}

export interface TicketDraft {
  draft: string
  note: string
  sourceCount: number
}

export interface ResolveTicketInput {
  answer: string
  createFaq: boolean
  category: string
  scope: string
}

export interface RuntimeSettings {
  webhookConfigured: boolean
  webhookHint: string
  apiKeyConfigured: boolean
  publicUrl: string
  model: string
  notifyOnFallback: boolean
  timeoutSeconds: number
  callbackConfigured: boolean
  callbackText: string
  adminPasswordDefault: boolean
  modelActive: boolean
  lastRebuild: string
  /** 企业微信智能机器人（API 模式 / 长连接） */
  aibotEnabled: boolean
  aibotConfigured: boolean
  aibotBotIdHint: string
  aibotHasSecret: boolean
  aibotWsUrl: string
  aibotChatIds: string[]
}

export interface SettingsStats {
  online: number
  review: number
  errors: number
  pending: number
  matchRate: number
  total: number
}

export interface SettingsBundle {
  settings: RuntimeSettings
  stats: SettingsStats
}

export interface SettingsInput {
  webhook?: string
  apiKey: string
  publicUrl: string
  model: string
  notify?: boolean
  timeoutSeconds: number
  aibotEnabled?: boolean
  aibotBotId?: string
  aibotSecret?: string
  aibotChatIds?: string
  aibotWsUrl?: string
}
