/**
 * 自动表单生成（入库信息卡自动回填）模块的数据契约。
 *
 * 页面只依赖这里的类型；真实接口字段在 `formFill.ts` 的 live adapter
 * 中映射。后端接口清单与运行方式见仓库根目录 README。
 */

export type FormTab = 'workbench' | 'resources' | 'tools' | 'exceptions' | 'unprocessed'
export type FormMode = 'mock' | 'live'
export type FormTaskStatus = 'new' | 'parsed' | 'generated'
export type FormChatRole = 'user' | 'assistant' | 'error' | 'note'

/** 项目参数：与 backend-python 的 PARAM_KEYS 保持一致。 */
export interface FormParams {
  unit_kw?: string
  project_code?: string
  date?: string
  dept?: string
  use_dept?: string
  manager?: string
  user?: string
  location?: string
  /** 图书汇总行的可选资产名称；留空时汇总行默认叫“图书”。 */
  book_name?: string
}

/** 文件级参数覆盖：key 为来源文件名（后端会归一化 文件1/file1/序号）。 */
export type FileParamsMap = Record<string, FormParams>

export interface FileMissingInfo {
  index: number
  label: string
  name: string
  display_name: string
  missing: string[]
}

export interface ParamIssue {
  file_index?: number
  file_label?: string
  file?: string
  field?: string
  message: string
}

export interface FormTaskSummary {
  id: string
  name: string
  created?: string
  updated?: string
  status: FormTaskStatus
  raw_count?: number
  item_count?: number
  missing_count?: number
  generated_name?: string | null
  generated_count?: number
  generated_templates?: string[]
  sheet?: string | null
  unit_kw?: string
}

export interface UploadedFile {
  path: string
  name: string
  size: number
}

/** 解析后的物品行，对应 /api/parse 的 `items[]`。 */
export interface FormItem {
  key: string
  name: string
  spec?: string
  brand?: string
  qty?: number
  unit?: string
  value?: number | null
  cls?: string
  source?: string
  missing?: string[]
  template_id?: string | null
  template_name?: string
}

export interface ParseGroup {
  template_id: string | null
  template_name: string
  available: boolean
  error?: string
  row_count?: number
  item_count?: number
  preview: FormItem[]
  missing: string[]
  missing_text?: string
  ai_fields?: Record<string, string[]>
}

export interface ParsedFileInfo {
  name: string
  kind: string
  status: 'ok' | 'no_items' | 'skipped' | 'error' | 'ignored'
  reason?: string
  warnings?: string[]
  preview?: string[]
  index?: number
  label?: string
  display_name?: string
  missing?: string[]
  rows_count?: number
  effective_params?: FormParams
  param_candidates?: FormParams
}

export interface FormProjectInfo {
  dept?: string
  mgmt_dept?: string
  manager?: string
  date?: string
  location?: string
  user?: string
}

export interface FormChatMessage {
  role: FormChatRole
  text: string
  time?: string
  profile?: string
  model?: string
}

export interface ParsedResult {
  task_id?: string
  task_name?: string
  path?: string | null
  sheets?: string[]
  sheet?: string | null
  task_sheet?: string | null
  raw_count?: number
  items: FormItem[]
  groups: ParseGroup[]
  total_items?: number
  missing: string[]
  missing_text?: string
  warnings: string[]
  files: ParsedFileInfo[]
  project?: FormProjectInfo
  mapping?: Record<string, string>
  header_row?: number | null
  chat?: FormChatMessage[]
  last_jobs?: GeneratedCard[]
  params?: FormParams
  generated_params?: FormParams
  file_params?: FileParamsMap
  file_values?: FileParamsMap
  file_missing?: FileMissingInfo[]
  param_issues?: ParamIssue[]
  param_candidates?: Record<string, FormParams>
  fee_rows?: FormFeeRow[]
  bundles?: FormBundle[]
}

export interface FormFeeRow {
  name?: string
  amount?: number | null
  allocated?: boolean
  recipient_count?: number
  reason?: string
}

export interface FormBundle {
  hardware?: string
  software?: string
  merged_name?: string
}

export interface ParseRequest {
  path: string
  filename?: string
  sheet?: string
  task_id?: string
  params: FormParams
  file_params?: FileParamsMap
  /** 只生成指定文件对应的信息卡（文件1 / file1 / 来源文件名均可）。 */
  file?: string
}

/** 生成前预览的一张信息卡。`rows` 按 `columns` 顺序排列。 */
export interface PreviewGroup {
  template_id: string | null
  template_name: string
  available: boolean
  error?: string
  columns: string[]
  rows: Array<Array<string | number | null>>
  row_keys: string[]
  row_ai_fields: string[][]
  row_count: number
  item_count: number
  preview: FormItem[]
  missing: string[]
  missing_text?: string
  ai_fields?: Record<string, string[]>
}

export interface CardPreviewResult {
  groups: PreviewGroup[]
  items: FormItem[]
  total_items: number
  missing: string[]
  missing_text?: string
  fee_rows?: FormFeeRow[]
  bundles?: FormBundle[]
  params?: FormParams
  file_params?: FileParamsMap
  file_values?: FileParamsMap
  file_missing?: FileMissingInfo[]
  param_issues?: ParamIssue[]
  param_candidates?: Record<string, FormParams>
}

export interface GeneratedCard {
  id: string
  name: string
  template_id?: string
  template_name?: string
  rows?: number
  missing?: string[]
  missing_text?: string
  validation?: Record<string, string[]>
  ai_fields?: Record<string, string[]>
  source?: string | null
  file_label?: string
}

export interface GenerateResult {
  generated: GeneratedCard[]
  missing: string[]
  missing_text?: string
  task_id?: string
  file_params?: FileParamsMap
  file_missing?: FileMissingInfo[]
  file_values?: FileParamsMap
  param_issues?: ParamIssue[]
}

export interface FormTemplateInfo {
  id: string
  display: string
  file?: string
  sheet?: string
  order?: number
  available: boolean
  columns: number
  required: number
  error?: string
  route?: string
}

export interface FormModelProfile {
  id: string
  name: string
  base_url: string
  model: string
  has_key: boolean
  allow_cloud: boolean
  is_local: boolean
  parse_fallback: boolean
}

export interface FormModels {
  active: string
  profiles: FormModelProfile[]
  active_profile?: FormModelProfile | null
}

export interface FormModelSaveInput {
  id: string
  name?: string
  base_url?: string
  model?: string
  api_key?: string
  allow_cloud?: boolean
  parse_fallback?: boolean
}

export interface FormAppSettings {
  previewRows?: number
  theme?: string
  density?: string
}

export interface UnitSuggestion {
  name: string
  count: number
  codes: Array<{ code: string; count: number }>
}

export interface UnitQueryResult {
  units: UnitSuggestion[]
  depts: string[]
}

export interface FormChatResult {
  reply: string
  params?: FormParams
  profile?: string
  model?: string
}

export interface ModelTestResult {
  ok?: boolean
  reply?: string
  error?: string
  model?: string
  latency_ms?: number
}

export interface FormToolResult {
  download?: string
  count?: number
  pages?: number | number[]
  total_pages?: number
  text?: string
  /** PDF 识别：成功页数 / 失败页数 / 失败页列表 / 文字层与模型来源统计 */
  recognized?: number
  failed?: number
  failed_pages?: number[]
  sources?: { text_layer?: number; model?: number }
}

export interface TaskMutationResult {
  ok?: boolean
  id?: string
  task?: FormTaskSummary
  tasks?: FormTaskSummary[]
}
