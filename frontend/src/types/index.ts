export interface FaqItem {
  id: number
  code: string
  question: string
  answer: string
  aliases: string[]
  category: string
  tags: string[]
  status: string
  confidence: string
  scope: string
  valid_from: string
  review_after: string
  source_ref: string
  support: number
  conflict_note: string
  alt_answers: string[]
  answer_source: unknown[]
  created_at: string
  updated_at: string
}

export interface TicketItem {
  id: number
  question: string
  asker: string
  asker_name?: string
  conversation: string
  conversation_name?: string
  channel: string
  status: string
  notify_state: string
  hits: Array<{ question?: string; answer?: string; confidence?: number }>
  intent: string
  subtype: string
  notice: string
  created_at: string
}

export interface AskResult {
  question: string
  reply: string
  intent: string
  subtype: string
  internal_notice: string
  intent_basis: string
  matched: boolean
  need_human: boolean
  transfer_reason: string
  confidence: string
  mode: string
  faq_id: number | null
  review_after: string
  sources: Array<Record<string, unknown>>
  dry_run?: boolean
  ok?: boolean
}

export interface StatsPayload {
  faq: Record<string, number>
  tickets: Record<string, number>
  ask: AskWindow
  ask_today: AskWindow
  ask_7d: AskWindow
}

export interface AskWindow {
  total: number
  matched: number
  missed: number
  errors: number
  match_rate: number
  recent: Array<Record<string, unknown>>
  top_miss: Array<{ question: string; n: number }>
}
