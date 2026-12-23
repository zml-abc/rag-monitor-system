/**
 * 自动表单生成（入库信息卡自动回填）· 前端接口层
 *
 * 对接 backend-python（FastAPI）的本地 HTTP API，路由与字段说明见
 * backend-python/INTEGRATION.md。
 *
 * 数据模式
 * - 默认 live：直接调用 FastAPI 后端；仅在 `.env.local` 显式设置
 *   `VITE_FORM_FILL_MODE=mock` 时才使用内置演示数据（离线预览界面用）。
 * - 默认 base：`/form-api`，由 Vite 代理到 `http://127.0.0.1:8000`；
 *   也可以设置 `VITE_FORM_FILL_BASE_URL` 直连（后端已开启 CORS）。
 *
 * 后端接口清单
 * - POST /api/upload                         multipart file → {path,name,size}
 * - POST /api/parse                          path、sheet、task_id、项目参数 → 解析结果
 * - POST /api/preview                       同上 → 每套模板的最终信息卡行（只读）
 * - POST /api/generate                      同上 → generated[] + missing[]
 * - GET  /api/tasks | /api/tasks/{id}       任务列表 / 任务完整恢复
 * - POST /api/tasks/new|rename|delete|params|item_override|field_override
 * - GET  /api/templates | POST /api/templates/upload
 * - GET  /api/models | POST /api/models/save|add|activate|test
 * - POST /api/ai/chat | /api/ai/clear
 * - GET  /api/settings | POST /api/settings
 * - GET  /api/units?kw=...
 * - POST /api/tool/pdf-to-images|pdf-ocr|image-ocr
 * - GET  /download/{id} | /files/classification.xlsx
 */

import axios from 'axios'
import type {
  CardPreviewResult,
  FormAppSettings,
  FormChatMessage,
  FormChatResult,
  FormItem,
  FormModelProfile,
  FormModelSaveInput,
  FormModels,
  FormParams,
  FormTaskSummary,
  FormTemplateInfo,
  FormToolResult,
  FileParamsMap,
  GenerateResult,
  GeneratedCard,
  ModelTestResult,
  ParseGroup,
  ParseRequest,
  ParsedResult,
  PreviewGroup,
  TaskMutationResult,
  UnitQueryResult,
  UploadedFile,
} from './formFillTypes'

export const FORM_FILL_ENDPOINTS = {
  health: '/api/health',
  upload: '/api/upload',
  parse: '/api/parse',
  preview: '/api/preview',
  generate: '/api/generate',
  tasks: '/api/tasks',
  newTask: '/api/tasks/new',
  task: (id: string) => `/api/tasks/${id}`,
  renameTask: '/api/tasks/rename',
  deleteTask: '/api/tasks/delete',
  saveParams: '/api/tasks/params',
  itemOverride: '/api/tasks/item_override',
  fieldOverride: '/api/tasks/field_override',
  exportTasks: '/api/tasks/export',
  templates: '/api/templates',
  uploadTemplate: '/api/templates/upload',
  models: '/api/models',
  saveModel: '/api/models/save',
  addModel: '/api/models/add',
  activateModel: '/api/models/activate',
  testModel: '/api/models/test',
  chat: '/api/ai/chat',
  clearChat: '/api/ai/clear',
  settings: '/api/settings',
  units: '/api/units',
  pdfToImages: '/api/tool/pdf-to-images',
  pdfOcr: '/api/tool/pdf-ocr',
  imageOcr: '/api/tool/image-ocr',
  jobParse: '/api/jobs/parse',
  jobPreview: '/api/jobs/preview',
  jobGenerate: '/api/jobs/generate',
  jobPdfOcr: '/api/jobs/pdf-ocr',
  job: (id: string) => `/api/jobs/${id}`,
  download: (id: string) => `/download/${id}`,
  classification: '/files/classification.xlsx',
} as const

const LIVE = import.meta.env.VITE_FORM_FILL_MODE !== 'mock'
const BASE_URL = ((import.meta.env.VITE_FORM_FILL_BASE_URL as string | undefined) || '/form-api').replace(/\/$/, '')

/** 当前数据模式，页面用它显示「演示数据 / 实时数据」。 */
export const FORM_FILL_MODE: 'mock' | 'live' = LIVE ? 'live' : 'mock'
/** 接口根地址（不含末尾斜杠）。 */
export const FORM_FILL_BASE = BASE_URL
/** 资产分类清单下载地址。 */
export const FORM_FILL_CLASSIFICATION_URL = `${BASE_URL}${FORM_FILL_ENDPOINTS.classification}`

/** 后端自检结果（来自 GET /api/health）。 */
export interface FormBackendHealth {
  ok: boolean
  service?: string
  version?: string
  templates_available?: number
  templates_total?: number
  llm?: { active?: string; profile?: string; model?: string; has_key?: boolean; ready?: boolean }
  error?: string
}

const client = axios.create({
  baseURL: BASE_URL,
  timeout: 180_000,
})

function normalizeError(error: unknown): Error {
  if (axios.isAxiosError(error)) {
    const data = error.response?.data as { error?: string } | undefined
    if (data?.error) return new Error(data.error)
    if (error.code === 'ECONNABORTED') return new Error('请求超时：资料解析或模型识别耗时较长，请稍后重试')
    if (!error.response) return new Error(`无法连接自动表单服务（${BASE_URL}），请确认 backend-python 已启动（默认 http://127.0.0.1:8000）`)
    return new Error(`接口请求失败（HTTP ${error.response.status}）`)
  }
  return error instanceof Error ? error : new Error(String(error))
}

client.interceptors.response.use(
  (response) => response,
  (error) => Promise.reject(normalizeError(error)),
)

/* ------------------------------------------------------------------ */
/* 工具                                                                */
/* ------------------------------------------------------------------ */

function sleep(ms = 160): Promise<void> {
  return new Promise((resolve) => window.setTimeout(resolve, ms))
}

function clone<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T
}

function pad2(value: number): string {
  return String(value).padStart(2, '0')
}

function nowStamp(): string {
  const date = new Date()
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())} ${pad2(date.getHours())}:${pad2(date.getMinutes())}:${pad2(date.getSeconds())}`
}

function nowClock(): string {
  const date = new Date()
  return `${pad2(date.getHours())}:${pad2(date.getMinutes())}`
}

function baseName(name: string): string {
  return name.replace(/\.[^.]+$/, '')
}

function asRecord(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' ? (value as Record<string, unknown>) : {}
}

async function readBlob(response: { data: Blob; headers: Record<string, unknown> }): Promise<{ blob: Blob; filename: string }> {
  const header = String(response.headers?.['content-disposition'] || '')
  const encoded = header.match(/filename\*=UTF-8''([^;]+)/i)
  const plain = header.match(/filename="?([^";]+)"?/i)
  let filename = encoded?.[1] ? decodeURIComponent(encoded[1]) : plain?.[1] || ''
  if (!filename) filename = `download-${Date.now()}.bin`
  return { blob: response.data, filename }
}

/* ------------------------------------------------------------------ */
/* mock 数据                                                           */
/* ------------------------------------------------------------------ */

const BOOK_TITLES = [
  '印刷品*勤志必读名人传记：霍金传',
  '印刷品*勤志必读名人传记：牛顿传',
  '印刷品*科学家的故事：最爱做的事 袁隆平（精装绘本）',
  '印刷品*科学家的故事：老船长和蓝鲸（精装绘本）',
  '印刷品*科学家的故事：敲打石头的人（精装绘本）',
  '印刷品*科学家的故事：数学怪人（精装绘本）',
  '印刷品*科学家的故事：白衣天使南丁格尔（精装绘本）',
  '印刷品*科学家的故事：本草药王李时珍（精装绘本）',
  '印刷品*科学家的故事：大航海家哥伦布（精装绘本）',
  '印刷品*科学家的故事：大探险家马可波罗（精装绘本）',
  '印刷品*科学家的故事：电学之父法拉第（精装绘本）',
  '印刷品*科学家的故事：相对论创始人爱因斯坦（精装绘本）',
  '印刷品*科学家的故事：镭的母亲居里夫人（精装绘本）',
  '印刷品*科学家的故事：进化论奠基人达尔文（精装绘本）',
  '印刷品*科学家的故事：发明大王爱迪生（精装绘本）',
  '印刷品*科学家的故事：天文望远镜伽利略（精装绘本）',
  '印刷品*科学家的故事：日心说哥白尼（精装绘本）',
  '印刷品*科学家的故事：浮力原理阿基米德（精装绘本）',
  '印刷品*科学家的故事：元素周期表门捷列夫（精装绘本）',
  '印刷品*科学家的故事：微生物学巴斯德（精装绘本）',
  '印刷品*科学家的故事：青霉素弗莱明（精装绘本）',
  '印刷品*科学家的故事：青蒿素屠呦呦（精装绘本）',
  '印刷品*科学家的故事：中国航天钱学森（精装绘本）',
  '印刷品*科学家的故事：数学家华罗庚（精装绘本）',
  '印刷品*科学家的故事：哥德巴赫猜想陈景润（精装绘本）',
  '印刷品*科学家的故事：气象学家竺可桢（精装绘本）',
  '印刷品*科学家的故事：地质学家李四光（精装绘本）',
  '印刷品*科学家的故事：桥梁专家茅以升（精装绘本）',
  '印刷品*科学家的故事：铁路之父詹天佑（精装绘本）',
  '印刷品*科学家的故事：博学家沈括（精装绘本）',
  '印刷品*科学家的故事：两弹元勋邓稼先（精装绘本）',
]

const KITCHEN_NAMES = [
  '不锈钢双层工作台',
  '四门高身雪柜',
  '双门热风消毒柜',
  '留样专用冰箱',
  '商用电磁灶',
  '排烟风柜',
  '台式绞肉机',
  '和面机',
  '蒸饭柜',
  '商用洗碗机',
  '保温送餐车',
  '不锈钢四层货架',
  '调味台',
  '三星水池',
  '灭蝇灯',
]

interface MockSeed {
  task: FormTaskSummary
  kitchen?: boolean
}

const MOCK_SEEDS: MockSeed[] = [
  {
    task: {
      id: 'mock-invoice',
      name: '发票.pdf',
      created: '2026-12-18 13:36:20',
      updated: '2026-12-18 13:36:20',
      status: 'generated',
      raw_count: 31,
      item_count: 31,
      missing_count: 5,
      generated_count: 1,
      generated_templates: ['其他固定资产信息卡（图书等）'],
      sheet: '明细',
      unit_kw: '示例小学',
    },
  },
  {
    task: {
      id: 'mock-food-a',
      name: '食品安全数字化综合管理平台...',
      created: '2026-12-18 12:32:05',
      updated: '2026-12-18 12:32:05',
      status: 'parsed',
      raw_count: 10,
      item_count: 10,
      missing_count: 5,
      generated_count: 0,
      generated_templates: [],
      sheet: '报价明细',
      unit_kw: '示例小学',
    },
    kitchen: true,
  },
  {
    task: {
      id: 'mock-blank-a',
      name: '新对话 11:57',
      created: '2026-12-18 11:57:09',
      updated: '2026-12-18 11:57:09',
      status: 'new',
      raw_count: 0,
      item_count: 0,
      missing_count: 0,
      generated_count: 0,
      generated_templates: [],
      unit_kw: '',
    },
  },
  {
    task: {
      id: 'mock-food-b',
      name: '食品安全数字化综合管理平台...',
      created: '2026-12-18 10:28:41',
      updated: '2026-12-18 10:28:41',
      status: 'parsed',
      raw_count: 10,
      item_count: 10,
      missing_count: 5,
      generated_count: 0,
      generated_templates: [],
      sheet: '报价明细',
      unit_kw: '示例小学',
    },
    kitchen: true,
  },
  {
    task: {
      id: 'mock-delivery-a',
      name: '送货单-示例幼儿园厨房...',
      created: '2026-12-17 17:57:22',
      updated: '2026-12-17 17:57:22',
      status: 'generated',
      raw_count: 31,
      item_count: 31,
      missing_count: 0,
      generated_count: 1,
      generated_templates: ['设备及家具资产信息卡'],
      sheet: '送货单',
      unit_kw: '示例幼儿园',
    },
    kitchen: true,
  },
  {
    task: {
      id: 'mock-delivery-b',
      name: '送货单-示例幼儿园厨房...',
      created: '2026-12-17 17:37:53',
      updated: '2026-12-17 17:37:53',
      status: 'generated',
      raw_count: 31,
      item_count: 31,
      missing_count: 0,
      generated_count: 1,
      generated_templates: ['设备及家具资产信息卡'],
      sheet: '送货单',
      unit_kw: '示例幼儿园',
    },
    kitchen: true,
  },
  {
    task: {
      id: 'mock-blank-b',
      name: '新对话 17:44',
      created: '2026-12-17 17:44:12',
      updated: '2026-12-17 17:44:12',
      status: 'new',
      raw_count: 0,
      item_count: 0,
      missing_count: 0,
      generated_count: 0,
      generated_templates: [],
      unit_kw: '',
    },
  },
  {
    task: {
      id: 'mock-mt',
      name: '示例小学厨房设备采购...',
      created: '2026-12-16 17:37:56',
      updated: '2026-12-16 17:37:56',
      status: 'parsed',
      raw_count: 9,
      item_count: 9,
      missing_count: 5,
      generated_count: 0,
      generated_templates: [],
      sheet: '采购清单',
      unit_kw: '示例小学',
    },
    kitchen: true,
  },
]

const MOCK_DEFAULTS: Record<string, FormParams> = {
  'mock-invoice': {
    unit_kw: '示例小学',
    project_code: '4403',
    date: '2026-01-09',
    dept: '教学部',
    use_dept: '教学部',
    manager: '图书管理员',
    user: '图书管理员',
    location: '图书室',
  },
  'mock-food-a': {
    unit_kw: '示例小学',
    project_code: '',
    date: '2026-01-09',
    dept: '',
    use_dept: '',
    manager: '',
    user: '公用',
    location: '',
  },
  'mock-food-b': { unit_kw: '示例小学', project_code: '', date: '', dept: '', manager: '', user: '公用', location: '' },
  'mock-delivery-a': {
    unit_kw: '示例幼儿园',
    project_code: '4403080012026001',
    date: '2026-01-06',
    dept: '后勤部',
    use_dept: '厨房',
    manager: '负责人',
    user: '公用',
    location: '幼儿园厨房',
  },
  'mock-delivery-b': {
    unit_kw: '示例幼儿园',
    project_code: '4403080012026001',
    date: '2026-01-06',
    dept: '后勤部',
    use_dept: '厨房',
    manager: '负责人',
    user: '公用',
    location: '幼儿园厨房',
  },
  'mock-mt': { unit_kw: '示例小学', project_code: '', date: '', dept: '', manager: '', user: '公用', location: '' },
}

const MOCK_TASKS: FormTaskSummary[] = MOCK_SEEDS.map((seed) => ({ ...seed.task }))

const mockParams: Record<string, FormParams> = {}
for (const [id, value] of Object.entries(MOCK_DEFAULTS)) mockParams[id] = { ...value }

const mockChats: Record<string, FormChatMessage[]> = {
  'mock-invoice': [
    {
      role: 'assistant',
      text: '已加载「发票.pdf」：识别 31 项，全部归入「其他固定资产信息卡（图书等）」。上次解析还差 5 项项目参数，补齐后重新预览即可生成。',
      time: '13:36',
      profile: 'DeepSeek',
      model: 'deepseek-chat',
    },
  ],
}

const mockItemOverrides: Record<string, Record<string, { cls?: string; template_id?: string }>> = {}
const mockFieldOverrides: Record<string, Record<string, Record<string, string>>> = {}

const mockGenerated: Record<string, GeneratedCard[]> = {
  'mock-invoice': [
    {
      id: 'mock-card-invoice',
      name: '发票_其他固定资产信息卡（图书等）.xlsx',
      template_id: 'other_fixed',
      template_name: '其他固定资产信息卡（图书等）',
      rows: 31,
      missing: [],
      validation: {},
      ai_fields: { 品牌: BOOK_TITLES.slice(0, 5) },
    },
  ],
  'mock-delivery-a': [
    {
      id: 'mock-card-delivery-a',
      name: '送货单-示例幼儿园厨房_设备及家具资产信息卡.xlsx',
      template_id: 'device',
      template_name: '设备及家具资产信息卡',
      rows: 31,
      missing: [],
      validation: {},
      ai_fields: {},
    },
  ],
  'mock-delivery-b': [
    {
      id: 'mock-card-delivery-b',
      name: '送货单-示例幼儿园厨房_设备及家具资产信息卡.xlsx',
      template_id: 'device',
      template_name: '设备及家具资产信息卡',
      rows: 31,
      missing: [],
      validation: {},
      ai_fields: {},
    },
  ],
}

const MOCK_MISSING = ['取得/验收日期', '管理部门', '管理人', '项目代码', '存放地点']

const KITCHEN_CLASSES = [
  'A02039900-其他办公设备',
  'A02040100-厨房设备',
  'A02040200-清洁设备',
]

function findMockTask(taskId: string): FormTaskSummary {
  const found = MOCK_TASKS.find((task) => task.id === taskId)
  if (found) return found
  return MOCK_TASKS[0]
}

function templateName(templateId: string | null | undefined): string {
  if (!templateId) return '待判定模板'
  return MOCK_TEMPLATES.find((item) => item.id === templateId)?.display || templateId
}

function templateAvailable(templateId: string | null | undefined): boolean {
  if (!templateId) return false
  return MOCK_TEMPLATES.find((item) => item.id === templateId)?.available ?? false
}

function mockItems(taskId: string): FormItem[] {
  const task = findMockTask(taskId)
  const seed = MOCK_SEEDS.find((item) => item.task.id === task.id)
  const count = Math.max(0, Math.min(task.item_count || 0, 32))
  const kitchen = Boolean(seed?.kitchen) || /厨房|设备|送货单|示例/.test(task.name)
  const overrides = mockItemOverrides[task.id] || {}
  const items: FormItem[] = []
  for (let index = 0; index < count; index += 1) {
    const override = overrides[`item-${index + 1}`] || {}
    const name = kitchen ? KITCHEN_NAMES[index % KITCHEN_NAMES.length] : BOOK_TITLES[index % BOOK_TITLES.length]
    const value = kitchen ? 320 + index * 137 : [700, 796, 596][index % 3]
    const templateId = override.template_id || (kitchen ? 'device' : 'other_fixed')
    items.push({
      key: `item-${index + 1}`,
      name,
      spec: kitchen ? '常规' : '常规',
      brand: kitchen ? '无' : '无',
      qty: kitchen ? 1 + (index % 3) : 20,
      unit: kitchen ? '台' : '本',
      value,
      cls: override.cls || (kitchen ? KITCHEN_CLASSES[index % KITCHEN_CLASSES.length] : 'A04010101-书籍、课本'),
      source: task.name,
      missing: [],
      template_id: templateId,
      template_name: templateName(templateId),
    })
  }
  return items
}

function groupItems(items: FormItem[], hasMissing: boolean): ParseGroup[] {
  const map = new Map<string, FormItem[]>()
  for (const item of items) {
    const key = item.template_id || 'pending'
    const list = map.get(key) || []
    list.push(item)
    map.set(key, list)
  }
  return Array.from(map.entries()).map(([key, preview]) => {
    const templateId = key === 'pending' ? null : key
    const available = templateAvailable(templateId)
    const aiFields: Record<string, string[]> = available
      ? { 品牌: preview.slice(0, 5).map((item) => item.name) }
      : {}
    return {
      template_id: templateId,
      template_name: templateName(templateId),
      available,
      error: templateId && !available ? '模板文件不可用，请在「模板 / 模型」里补充 xlsx 模板' : '',
      row_count: preview.length,
      item_count: preview.length,
      preview,
      missing: hasMissing ? [...MOCK_MISSING] : [],
      missing_text: hasMissing ? MOCK_MISSING.join('\n') : '',
      ai_fields: aiFields,
    }
  })
}

function buildMockParse(taskId: string): ParsedResult {
  const task = findMockTask(taskId)
  const items = mockItems(taskId)
  const groups = groupItems(items, Boolean(task.missing_count))
  const generated = mockGenerated[task.id] || []
  return {
    task_id: task.id,
    task_name: task.name,
    path: task.status === 'new' ? null : `mock://upload/${task.id}`,
    sheets: task.status === 'new' ? [] : ['明细', '发票', 'Sheet1'],
    sheet: task.sheet || null,
    task_sheet: task.sheet || null,
    raw_count: task.raw_count || 0,
    items,
    groups,
    total_items: items.length,
    missing: task.missing_count ? [...MOCK_MISSING] : [],
    missing_text: task.missing_count
      ? `发票.pdf 还缺这些信息：\n${MOCK_MISSING.map((item) => `- ${item}`).join('\n')}`
      : '',
    warnings: task.status === 'new' ? [] : ['金额未标注币种，按人民币处理；生成前请人工复核。'],
    files:
      task.status === 'new'
        ? []
        : [
            {
              name: task.name,
              kind: task.name.toLowerCase().endsWith('.pdf') ? 'PDF' : 'XLSX',
              status: 'ok',
              reason: `识别 ${items.length} 项，归入 ${groups.length} 套模板`,
              warnings: ['视觉模型识别结果需人工复核'],
            },
          ],
    project: {
      mgmt_dept: mockParams[task.id]?.dept || '',
      dept: mockParams[task.id]?.use_dept || '',
      manager: mockParams[task.id]?.manager || '',
      user: mockParams[task.id]?.user || '',
      location: mockParams[task.id]?.location || '',
      date: mockParams[task.id]?.date || '',
    },
    mapping: { 名称: '资产名称', 规格: '规格型号', 数量: '数量', 单价: '单价', 总价: '原值' },
    header_row: 2,
    chat: clone(mockChats[task.id] || []),
    last_jobs: clone(generated),
    params: { ...mockParams[task.id] },
    generated_params: generated.length ? { ...mockParams[task.id] } : {},
    fee_rows: [],
    bundles: [],
  }
}

const CARD_COLUMNS = [
  '资产编号',
  '资产名称',
  '资产分类',
  '规格型号',
  '品牌',
  '数量',
  '计量单位',
  '单价（元）',
  '原值（元）',
  '取得/验收日期',
  '项目代码',
  '管理部门',
  '使用部门',
  '管理人',
  '使用人',
  '存放地点',
]

const PREVIEW_REQUIRED = ['取得/验收日期', '项目代码', '管理部门', '管理人', '存放地点']

function previewMissing(params: FormParams): string[] {
  const map: Record<string, string | undefined> = {
    '取得/验收日期': params.date,
    管理部门: params.dept,
    管理人: params.manager,
    项目代码: params.project_code,
    存放地点: params.location,
  }
  return Object.entries(map)
    .filter(([, value]) => !String(value || '').trim())
    .map(([key]) => key)
}

function previewValue(
  column: string,
  item: import('./formFillTypes').FormItem,
  params: FormParams,
): string | number | null {
  switch (column) {
    case '资产编号':
      return ''
    case '资产名称':
      return item.name
    case '资产分类':
      return item.cls || ''
    case '规格型号':
      return item.spec || ''
    case '品牌':
      return item.brand || ''
    case '数量':
      return item.qty ?? ''
    case '计量单位':
    case '单位':
      return item.unit || ''
    case '单价（元）':
      return item.value ?? ''
    case '原值（元）':
      return item.value == null ? '' : Number(item.value) * Number(item.qty || 1)
    case '取得/验收日期':
      return params.date || ''
    case '项目代码':
      return params.project_code || ''
    case '管理部门':
      return params.dept || ''
    case '使用部门':
      return params.use_dept || params.dept || ''
    case '管理人':
      return params.manager || ''
    case '使用人':
      return params.user || ''
    case '存放地点':
      return params.location || ''
    default:
      return ''
  }
}

function buildMockPreview(taskId: string): CardPreviewResult {
  const task = findMockTask(taskId)
  const params = { ...mockParams[task.id] }
  const items = mockItems(task.id)
  const overrides = mockFieldOverrides[task.id] || {}
  const groups = groupItems(items, false)
  const previewGroups: PreviewGroup[] = groups.map((group) => {
    const groupItemsList = group.preview
    const rows = groupItemsList.map((item) => {
      const fieldOverride = overrides[item.key] || {}
      return CARD_COLUMNS.map((column) => {
        const override = fieldOverride[column]
        if (override !== undefined) return override === '' ? null : override
        return previewValue(column, item, params)
      })
    })
    const rowAiFields = rows.map((_row, rowIndex) => {
      const item = groupItemsList[rowIndex]
      const fieldOverride = overrides[item?.key || ''] || {}
      const fields: string[] = []
      if (group.available && rowIndex < 5 && fieldOverride['品牌'] === undefined) fields.push('品牌')
      return fields
    })
    const available = group.available
    const missing = available
      ? PREVIEW_REQUIRED.filter((field) => {
          const index = CARD_COLUMNS.indexOf(field)
          return rows.every((row) => row[index] == null || row[index] === '')
        })
      : []
    const aiFields: Record<string, string[]> = {}
    for (let rowIndex = 0; rowIndex < rowAiFields.length; rowIndex += 1) {
      for (const field of rowAiFields[rowIndex]) {
        if (!aiFields[field]) aiFields[field] = []
        aiFields[field].push(groupItemsList[rowIndex]?.name || '')
      }
    }
    return {
      template_id: group.template_id,
      template_name: group.template_name,
      available,
      error: group.error,
      columns: [...CARD_COLUMNS],
      rows,
      row_keys: groupItemsList.map((item) => item.key),
      row_ai_fields: rowAiFields,
      row_count: rows.length,
      item_count: groupItemsList.length,
      preview: groupItemsList,
      missing,
      missing_text: missing.join('\n'),
      ai_fields: aiFields,
    }
  })

  const missing = PREVIEW_REQUIRED.filter((field) => {
    const index = CARD_COLUMNS.indexOf(field)
    return previewGroups
      .filter((group) => group.available)
      .every((group) => group.rows.every((row) => row[index] == null || row[index] === ''))
  })

  return {
    groups: previewGroups,
    items: clone(items),
    total_items: items.length,
    missing,
    missing_text: missing.length
      ? `${task.name} 生成前还缺：\n${missing.map((item) => `- ${item}`).join('\n')}`
      : '',
    fee_rows: [],
    bundles: [],
    params,
  }
}

function refreshMockTaskSummary(task: FormTaskSummary): void {
  const index = MOCK_TASKS.findIndex((item) => item.id === task.id)
  if (index >= 0) MOCK_TASKS[index] = { ...task }
}

function mockUnits(keyword: string): UnitQueryResult {
  const value = keyword.trim()
  if (!value) return { units: [], depts: [] }
  if (/示例小学/.test(value)) {
    return {
      units: [
        {
          name: '示例小学',
          count: 142,
          codes: [
            { code: '4403080012026001', count: 8 },
            { code: '4403', count: 3 },
          ],
        },
      ],
      depts: ['教学部 / 图书管理员', '总务处 / 负责人'],
    }
  }
  if (/示例幼儿园/.test(value)) {
    return {
      units: [
        {
          name: '示例幼儿园',
          count: 89,
          codes: [
            { code: '4403080012026002', count: 6 },
            { code: '4403', count: 2 },
          ],
        },
      ],
      depts: ['后勤部 / 李老师', '教学部 / 负责人'],
    }
  }
  return {
    units: [
      {
        name: value.includes('小学') ? value : `示例${value}`,
        count: 126,
        codes: [
          { code: '4403', count: 12 },
          { code: '4403080012026001', count: 4 },
        ],
      },
    ],
    depts: ['教学部 / 图书管理员', '总务处 / 负责人'],
  }
}

const MOCK_TEMPLATES: FormTemplateInfo[] = [
  { id: 'land', display: '土地资产信息卡', file: '1_土地资产信息卡.xlsx', available: false, columns: 0, required: 0, error: '模板工作表无法读取，请补充', route: 'A01*' },
  { id: 'house', display: '房屋资产信息卡', file: '2_房屋资产信息卡.xlsx', available: true, columns: 28, required: 14, route: 'A02*（房屋）' },
  { id: 'vehicle', display: '车辆资产信息卡', file: '3_车辆资产信息卡.xlsx', available: true, columns: 26, required: 13, route: 'A0203*' },
  { id: 'device', display: '设备及家具资产信息卡', file: '4_设备及家具资产信息卡（经常）.xlsx', available: true, columns: 24, required: 12, route: 'A02*/A05*' },
  { id: 'other_fixed', display: '其他固定资产信息卡（图书等）', file: '5_其他固定资产信息卡（图书等）.xlsx', available: true, columns: 16, required: 10, route: 'A04/A06/A07*' },
  { id: 'intangible', display: '专利及信息数据等无形资产信息卡', file: '6_专利及信息数据等无形资产信息卡（经常）.xlsx', available: true, columns: 22, required: 11, route: 'A08*' },
  { id: 'land_use', display: '土地使用权资产信息卡', file: '6_1土地使用权资产信息卡.xlsx', available: false, columns: 0, required: 0, error: '模板文件损坏，请补充', route: 'A0102*' },
  { id: 'transport_infra', display: '交通公共基础设施资产信息卡', file: '7_交通公共基础设施资产信息卡.xlsx', available: true, columns: 30, required: 15, route: 'A0201*' },
  { id: 'water_infra', display: '水利公共基础设施资产信息卡', file: '8_水利公共基础设施资产信息卡.xlsx', available: true, columns: 30, required: 15, route: 'A0202*' },
  { id: 'municipal_infra', display: '市政公共基础设施资产信息卡', file: '9_市政公共基础设施资产信息卡.xlsx', available: true, columns: 30, required: 15, route: 'A0204*' },
  { id: 'public_infra', display: '其他公共基础设施资产信息卡', file: '10_其他公共基础设施资产信息卡.xlsx', available: true, columns: 29, required: 14, route: 'A0299*' },
  { id: 'reserve', display: '政府储备物资资产信息卡', file: '11_政府储备物资资产信息卡.xlsx', available: true, columns: 20, required: 10, route: 'A0301*' },
  { id: 'relic', display: '文物文化资产信息卡', file: '12_文物文化资产信息卡.xlsx', available: false, columns: 0, required: 0, error: '模板文件损坏，请补充', route: 'A0302*' },
  { id: 'housing', display: '保障性住房资产信息卡', file: '13_保障性住房资产信息卡.xlsx', available: true, columns: 25, required: 13, route: 'A0303*' },
  { id: 'long_term_invest', display: '长期投资信息卡', file: '15_长期投资信息卡.xlsx', available: true, columns: 18, required: 9, route: 'A0901*' },
  { id: 'ppp', display: 'PPP 项目资产信息卡', file: '16_PPP项目资产信息卡.xlsx', available: true, columns: 26, required: 13, route: 'A0299*（PPP）' },
  { id: 'agency', display: '受托代理资产信息卡', file: '17_受托代理资产信息卡.xlsx', available: true, columns: 19, required: 10, route: 'A1001*' },
]

const mockModels: FormModels = {
  active: 'deepseek',
  profiles: [
    {
      id: 'deepseek',
      name: 'DeepSeek',
      base_url: 'https://api.deepseek.com',
      model: 'deepseek-chat',
      has_key: true,
      allow_cloud: true,
      is_local: false,
      parse_fallback: false,
    },
    {
      id: 'qianfan',
      name: '百度千帆 DeepSeek（视觉）',
      base_url: 'https://qianfan.baidubce.com/v2',
      model: 'deepseek-v4.1-flash-1017',
      has_key: true,
      allow_cloud: true,
      is_local: false,
      parse_fallback: true,
    },
    {
      id: 'ollama',
      name: '本地 / 其他 OpenAI 兼容',
      base_url: 'http://127.0.0.1:11434/v1',
      model: 'qwen2.5:7b',
      has_key: false,
      allow_cloud: false,
      is_local: true,
      parse_fallback: false,
    },
  ],
  active_profile: null,
}
mockModels.active_profile = mockModels.profiles[0]

const mockSettings: FormAppSettings = { previewRows: 200, theme: 'dark', density: 'comfortable' }

/* ------------------------------------------------------------------ */
/* mock 接口实现                                                       */
/* ------------------------------------------------------------------ */

async function mockGetTasks(): Promise<FormTaskSummary[]> {
  await sleep(120)
  return clone(MOCK_TASKS)
}

async function mockCreateTask(): Promise<TaskMutationResult> {
  await sleep(120)
  const task: FormTaskSummary = {
    id: `mock-${Date.now().toString(36)}`,
    name: `新对话 ${nowClock()}`,
    created: nowStamp(),
    updated: nowStamp(),
    status: 'new',
    raw_count: 0,
    item_count: 0,
    missing_count: 0,
    generated_count: 0,
    generated_templates: [],
    unit_kw: '',
  }
  MOCK_TASKS.unshift(task)
  mockParams[task.id] = {}
  mockChats[task.id] = []
  return { ok: true, id: task.id, task: clone(task), tasks: clone(MOCK_TASKS) }
}

async function mockGetTask(id: string): Promise<ParsedResult> {
  await sleep(280)
  return buildMockParse(id)
}

async function mockRenameTask(id: string, name: string): Promise<void> {
  await sleep(100)
  const task = findMockTask(id)
  task.name = name.slice(0, 120)
  task.updated = nowStamp()
  refreshMockTaskSummary(task)
}

async function mockDeleteTask(id: string): Promise<void> {
  await sleep(100)
  const index = MOCK_TASKS.findIndex((task) => task.id === id)
  if (index >= 0) MOCK_TASKS.splice(index, 1)
  delete mockParams[id]
  delete mockChats[id]
  delete mockItemOverrides[id]
  delete mockFieldOverrides[id]
  delete mockGenerated[id]
}

async function mockSaveParams(id: string, params: FormParams): Promise<void> {
  await sleep(90)
  mockParams[id] = { ...params }
  const task = MOCK_TASKS.find((item) => item.id === id)
  if (task) {
    task.unit_kw = params.unit_kw || ''
    task.updated = nowStamp()
  }
}

async function mockUpload(file: File): Promise<UploadedFile> {
  await sleep(360)
  return {
    path: `mock://upload/${encodeURIComponent(file.name)}`,
    name: file.name,
    size: file.size || 1024 * 1024,
  }
}

async function mockParse(request: ParseRequest): Promise<ParsedResult> {
  await sleep(620)
  const file = request.filename || '上传资料.xlsx'
  const task = request.task_id ? MOCK_TASKS.find((item) => item.id === request.task_id) : undefined
  if (!task) {
    return mockParse({
      ...request,
      task_id: (await mockCreateTask()).id,
    })
  }
  if (task.name !== file) {
    delete mockItemOverrides[task.id]
    delete mockFieldOverrides[task.id]
  }
  if (task.status === 'new' || /^新对话/.test(task.name)) task.name = file
  task.status = 'parsed'
  task.raw_count = 31
  task.item_count = 31
  task.missing_count = 5
  task.generated_count = 0
  task.generated_templates = []
  task.generated_name = null
  task.sheet = request.sheet || '明细'
  task.updated = nowStamp()
  mockParams[task.id] = { ...(request.params || {}) }
  delete mockGenerated[task.id]
  refreshMockTaskSummary(task)
  return buildMockParse(task.id)
}

async function mockPreview(request: ParseRequest): Promise<CardPreviewResult> {
  await sleep(380)
  const task = request.task_id ? MOCK_TASKS.find((item) => item.id === request.task_id) : MOCK_TASKS[0]
  if (!task) throw new Error('请先上传并解析资料')
  mockParams[task.id] = { ...(request.params || {}) }
  return buildMockPreview(task.id)
}

async function mockGenerate(request: ParseRequest): Promise<GenerateResult> {
  await sleep(540)
  const task = request.task_id ? MOCK_TASKS.find((item) => item.id === request.task_id) : MOCK_TASKS[0]
  if (!task) throw new Error('请先上传并解析资料')
  mockParams[task.id] = { ...(request.params || {}) }
  const preview = buildMockPreview(task.id)
  const base = baseName(task.name)
  const generated: GeneratedCard[] = preview.groups
    .filter((group) => group.available && group.rows.length)
    .map((group, index) => ({
      id: `mock-card-${task.id}-${index}-${Date.now().toString(36)}`,
      name: `${base}_${group.template_name}.xlsx`,
      template_id: group.template_id || '',
      template_name: group.template_name,
      rows: group.row_count,
      missing: group.missing,
      missing_text: group.missing_text,
      validation: {},
      ai_fields: group.ai_fields,
    }))
  mockGenerated[task.id] = generated
  task.status = 'generated'
  task.generated_count = generated.length
  task.generated_templates = generated.map((item) => item.template_name || '')
  task.missing_count = preview.missing.length
  task.updated = nowStamp()
  refreshMockTaskSummary(task)
  return { generated, missing: preview.missing, missing_text: preview.missing_text, task_id: task.id }
}

async function mockSaveItemOverride(
  taskId: string,
  key: string,
  cls: string,
  templateId: string,
): Promise<void> {
  await sleep(120)
  const taskOverrides = mockItemOverrides[taskId] || {}
  const entry = taskOverrides[key] || {}
  if (cls.trim()) entry.cls = cls.trim()
  else delete entry.cls
  if (templateId) entry.template_id = templateId
  else delete entry.template_id
  if (Object.keys(entry).length) taskOverrides[key] = entry
  else delete taskOverrides[key]
  mockItemOverrides[taskId] = taskOverrides
}

async function mockSaveFieldOverride(
  taskId: string,
  overrides: Record<string, Record<string, string>>,
): Promise<void> {
  await sleep(120)
  const taskOverrides = mockFieldOverrides[taskId] || {}
  for (const [key, fields] of Object.entries(overrides)) {
    const entry = taskOverrides[key] || {}
    Object.assign(entry, fields)
    taskOverrides[key] = entry
  }
  mockFieldOverrides[taskId] = taskOverrides
}

async function mockChat(taskId: string, message: string, _includeContext: boolean): Promise<FormChatResult> {
  await sleep(520)
  const task = findMockTask(taskId)
  const chat = mockChats[task.id] || []
  chat.push({ role: 'user', text: message, time: nowClock() })

  const missing = mockParams[task.id] ? previewMissing(mockParams[task.id]) : MOCK_MISSING
  let reply = '已收到。你可以继续上传资料、修正分类，或者让我解释某个字段的填法。'
  let params: FormParams | undefined

  if (/起草|缺项通知/.test(message)) {
    reply =
      `【${baseName(task.name)} 入库资料补充】\n` +
      `还需要学校确认以下 ${missing.length || MOCK_MISSING.length} 项：\n` +
      `${(missing.length ? missing : MOCK_MISSING).map((item) => `· ${item}`).join('\n')}\n` +
      '补齐后我会重新预览并生成信息卡，麻烦直接回复在群里即可。'
  } else if (/分析当前任务/.test(message)) {
    reply =
      `任务「${task.name}」：已识别 ${task.item_count || 0} 项，归入 ${task.generated_templates?.[0] || '资产信息卡模板'}。` +
      `当前${missing.length ? `还差 ${missing.length} 项参数（${missing.join('、')}）` : '参数已齐全，可以生成'}。` +
      '建议先预览信息卡，重点核对资产分类、单价与数量；AI 提取的品牌字段需要人工复核。'
  } else if (/项目参数|项目代码|管理部门|存放地点/.test(message) && /提取|补|填/.test(message)) {
    params = {
      unit_kw: mockParams[task.id]?.unit_kw || '示例小学',
      project_code: mockParams[task.id]?.project_code || '4403',
      date: mockParams[task.id]?.date || '2026-01-09',
      dept: mockParams[task.id]?.dept || '教学部',
      use_dept: mockParams[task.id]?.use_dept || '教学部',
      manager: mockParams[task.id]?.manager || '图书管理员',
      user: mockParams[task.id]?.user || '图书管理员',
      location: mockParams[task.id]?.location || '图书室',
    }
    mockParams[task.id] = { ...params }
    reply = '已按资料与历史台账填入项目参数：项目代码 4403、日期 2026-01-09、管理部门教学部、管理人图书管理员、存放地点图书室。请核对后再预览。'
  } else if (/规格|品牌|分类|单价|日期|缺口/.test(message)) {
    reply =
      '这类字段以预览表为准：浅蓝色单元格是 AI 从资料中提取、需要人工复核的字段；空单元格是模板必填但资料里没有的信息。' +
      '修改后可以重新生成，模板样式不会改变。'
  }

  chat.push({
    role: 'assistant',
    text: reply,
    time: nowClock(),
    profile: 'DeepSeek',
    model: 'deepseek-chat',
  })
  mockChats[task.id] = chat.slice(-100)
  task.updated = nowStamp()
  return {
    reply,
    params,
    profile: 'DeepSeek',
    model: 'deepseek-chat',
  }
}

async function mockClearChat(taskId: string): Promise<void> {
  await sleep(80)
  mockChats[taskId] = []
}

async function mockSaveModel(input: FormModelSaveInput): Promise<FormModels> {
  await sleep(180)
  const profile = mockModels.profiles.find((item) => item.id === input.id)
  if (!profile) throw new Error('模型方案不存在，请先新增模型')
  if (input.name !== undefined) profile.name = input.name
  if (input.base_url !== undefined) profile.base_url = input.base_url
  if (input.model !== undefined) profile.model = input.model
  if (input.api_key) profile.has_key = true
  if (input.allow_cloud !== undefined) profile.allow_cloud = input.allow_cloud
  if (input.parse_fallback !== undefined) profile.parse_fallback = input.parse_fallback
  mockModels.active = profile.id
  mockModels.active_profile = profile
  return clone(mockModels)
}

async function mockAddModel(name: string): Promise<FormModels> {
  await sleep(140)
  const profile: FormModelProfile = {
    id: `model-${Date.now().toString(36)}`,
    name: name || '新模型方案',
    base_url: '',
    model: '',
    has_key: false,
    allow_cloud: false,
    is_local: false,
    parse_fallback: false,
  }
  mockModels.profiles.push(profile)
  mockModels.active = profile.id
  mockModels.active_profile = profile
  return clone(mockModels)
}

async function mockActivateModel(id: string): Promise<FormModels> {
  await sleep(100)
  const profile = mockModels.profiles.find((item) => item.id === id)
  if (!profile) throw new Error('模型方案不存在')
  mockModels.active = id
  mockModels.active_profile = profile
  return clone(mockModels)
}

async function mockTestModel(id: string): Promise<ModelTestResult> {
  await sleep(640)
  const profile = mockModels.profiles.find((item) => item.id === id)
  if (!profile) return { ok: false, error: '模型方案不存在' }
  if (!profile.base_url) return { ok: false, error: '请先填写 Base URL' }
  if (!profile.model) return { ok: false, error: '请先填写模型名' }
  if (!profile.is_local && !profile.has_key) return { ok: false, error: '云端模型需要 API Key' }
  return { ok: true, reply: '连接正常', model: profile.model, latency_ms: 187 }
}

async function mockUploadTemplate(templateId: string, file: File): Promise<FormTemplateInfo> {
  await sleep(480)
  const template = MOCK_TEMPLATES.find((item) => item.id === templateId)
  if (!template) throw new Error('模板不存在')
  template.available = true
  template.error = ''
  template.file = file.name.endsWith('.xlsx') ? file.name : template.file
  template.columns = template.columns || 24
  template.required = template.required || 12
  return clone(template)
}

async function mockPdfToImages(_file: File, pages: string, dpi: number): Promise<FormToolResult> {
  await sleep(560)
  const count = pages.trim() === '' ? 3 : pages.split(',').length
  return { download: '', count, pages: count, total_pages: Math.max(count, 3), text: `演示模式：${dpi}dpi / ${count} 页` }
}

async function mockPdfOcr(_file: File, _dpi: number, _pages: string): Promise<FormToolResult> {
  await sleep(540)
  return {
    text:
      '（演示识别结果）\n采购清单\n1. 不锈钢双层工作台 2 台 单价 1,280.00 元\n2. 四门高身雪柜 1 台 单价 6,800.00 元\n3. 双门热风消毒柜 2 台 单价 3,600.00 元\n合计：15,480.00 元\n备注：金额需人工复核，PDF/图片识别依赖视觉模型。',
  }
}

async function mockImageOcr(_files: File[]): Promise<FormToolResult> {
  await sleep(620)
  return {
    text:
      '（演示识别结果）\n发票号码：DEMO-INVOICE-0001\n购买方：示例小学\n货物名称：图书一批（31 册）\n金额：￥21,900.00\n开票日期：2026-01-09',
  }
}

/* ------------------------------------------------------------------ */
/* live adapter                                                        */
/* ------------------------------------------------------------------ */

function asParsed(raw: Record<string, unknown>): ParsedResult {
  const parsed = raw as unknown as ParsedResult
  return {
    ...parsed,
    items: parsed.items || [],
    groups: parsed.groups || [],
    missing: parsed.missing || [],
    warnings: parsed.warnings || [],
    files: parsed.files || [],
  }
}

/* ------------------------------------------------------------------ */
/* 对外接口                                                            */
/* ------------------------------------------------------------------ */

export async function getBackendHealth(): Promise<FormBackendHealth> {
  if (!LIVE) return { ok: true, service: 'mock', version: 'demo', templates_available: 14, templates_total: 17 }
  try {
    const { data } = await client.get<FormBackendHealth>(FORM_FILL_ENDPOINTS.health)
    return { ...data, ok: data.ok !== false }
  } catch (error) {
    return { ok: false, error: (error as Error).message }
  }
}

export async function listTasks(): Promise<FormTaskSummary[]> {
  if (!LIVE) return mockGetTasks()
  const { data } = await client.get<{ tasks?: FormTaskSummary[] }>(FORM_FILL_ENDPOINTS.tasks)
  return data.tasks || []
}

export async function createTask(): Promise<TaskMutationResult> {
  if (!LIVE) return mockCreateTask()
  const { data } = await client.post<TaskMutationResult>(FORM_FILL_ENDPOINTS.newTask, {})
  return data
}

export async function getTask(taskId: string): Promise<ParsedResult> {
  if (!LIVE) return mockGetTask(taskId)
  const { data } = await client.get<Record<string, unknown>>(FORM_FILL_ENDPOINTS.task(taskId))
  return asParsed(data)
}

export async function renameTask(taskId: string, name: string): Promise<void> {
  if (!LIVE) return mockRenameTask(taskId, name)
  await client.post(FORM_FILL_ENDPOINTS.renameTask, { task_id: taskId, name })
}

export async function deleteTask(taskId: string): Promise<void> {
  if (!LIVE) return mockDeleteTask(taskId)
  await client.post(FORM_FILL_ENDPOINTS.deleteTask, { task_id: taskId })
}

export async function saveTaskParams(
  taskId: string,
  params: FormParams,
  fileParams?: FileParamsMap,
): Promise<void> {
  if (!LIVE) return mockSaveParams(taskId, params)
  const payload: Record<string, unknown> = { task_id: taskId, params }
  if (fileParams) payload.file_params = fileParams
  await client.post(FORM_FILL_ENDPOINTS.saveParams, payload)
}

/** 进度回调：percent 0-100，stage 为后端返回的阶段文案。 */
export type FormProgressHandler = (percent: number, stage: string) => void

interface FormJobState {
  status: 'running' | 'done' | 'error'
  percent: number
  stage: string
  error?: string | null
  result?: unknown
}

/** 提交后台作业并轮询进度，完成后返回 result。 */
async function runJob<T>(startPath: string, body: FormData, onProgress?: FormProgressHandler): Promise<T> {
  const { data: started } = await client.post<{ job_id: string }>(startPath, body)
  const jobId = started?.job_id
  if (!jobId) throw new Error('后端未返回任务编号')
  const began = Date.now()
  for (;;) {
    await new Promise((resolve) => window.setTimeout(resolve, 400))
    const { data: job } = await client.get<FormJobState>(FORM_FILL_ENDPOINTS.job(jobId))
    onProgress?.(Math.max(0, Math.min(100, Math.round(Number(job.percent) || 0))), job.stage || '')
    if (job.status === 'done') return job.result as T
    if (job.status === 'error') throw new Error(job.error || '任务执行失败')
    if (Date.now() - began > 15 * 60_000) throw new Error('任务超时，请重试')
  }
}

export async function uploadFile(file: File, onProgress?: FormProgressHandler): Promise<UploadedFile> {
  if (!LIVE) return mockUpload(file)
  const body = new FormData()
  body.append('file', file)
  const { data } = await client.post<UploadedFile>(FORM_FILL_ENDPOINTS.upload, body, {
    onUploadProgress: (event) => {
      if (!onProgress || !event.total) return
      onProgress(Math.min(99, Math.round((event.loaded / event.total) * 100)), '上传中')
    },
  })
  return data
}

function parseFormData(request: ParseRequest): FormData {
  const body = new FormData()
  body.append('path', request.path)
  if (request.filename) body.append('filename', request.filename)
  if (request.sheet) body.append('sheet', request.sheet)
  if (request.task_id) body.append('task_id', request.task_id)
  if (request.file) body.append('file', request.file)
  if (request.file_params && Object.keys(request.file_params).length) {
    body.append('file_params', JSON.stringify(request.file_params))
  }
  for (const [key, value] of Object.entries(request.params || {})) {
    if (value !== undefined && value !== null && String(value).trim() !== '') body.append(key, String(value).trim())
  }
  return body
}

export async function parseDocument(
  request: ParseRequest,
  onProgress?: FormProgressHandler,
): Promise<ParsedResult> {
  if (!LIVE) return mockParse(request)
  const data = await runJob<Record<string, unknown>>(
    FORM_FILL_ENDPOINTS.jobParse,
    parseFormData(request),
    onProgress,
  )
  return asParsed(data)
}

export async function previewCards(
  request: ParseRequest,
  onProgress?: FormProgressHandler,
): Promise<CardPreviewResult> {
  if (!LIVE) return mockPreview(request)
  const data = await runJob<CardPreviewResult>(
    FORM_FILL_ENDPOINTS.jobPreview,
    parseFormData(request),
    onProgress,
  )
  return {
    ...data,
    groups: data.groups || [],
    items: data.items || [],
    total_items: data.total_items || 0,
    missing: data.missing || [],
  }
}

export async function generateCards(
  request: ParseRequest,
  onProgress?: FormProgressHandler,
): Promise<GenerateResult> {
  if (!LIVE) return mockGenerate(request)
  const data = await runJob<GenerateResult>(
    FORM_FILL_ENDPOINTS.jobGenerate,
    parseFormData(request),
    onProgress,
  )
  return { ...data, generated: data.generated || [], missing: data.missing || [] }
}

export async function saveItemOverride(
  taskId: string,
  key: string,
  cls: string,
  templateId: string,
): Promise<void> {
  if (!LIVE) return mockSaveItemOverride(taskId, key, cls, templateId)
  await client.post(FORM_FILL_ENDPOINTS.itemOverride, { task_id: taskId, key, cls, template_id: templateId })
}

export async function saveFieldOverride(
  taskId: string,
  overrides: Record<string, Record<string, string>>,
): Promise<void> {
  if (!LIVE) return mockSaveFieldOverride(taskId, overrides)
  await client.post(FORM_FILL_ENDPOINTS.fieldOverride, { task_id: taskId, overrides })
}

export async function chatWithTask(taskId: string, message: string, includeContext: boolean): Promise<FormChatResult> {
  if (!LIVE) return mockChat(taskId, message, includeContext)
  const { data } = await client.post<FormChatResult>(FORM_FILL_ENDPOINTS.chat, {
    task_id: taskId,
    message,
    include_context: includeContext,
  })
  return data
}

export async function clearTaskChat(taskId: string): Promise<void> {
  if (!LIVE) return mockClearChat(taskId)
  await client.post(FORM_FILL_ENDPOINTS.clearChat, { task_id: taskId })
}

export async function listTemplates(): Promise<FormTemplateInfo[]> {
  if (!LIVE) {
    await sleep(100)
    return clone(MOCK_TEMPLATES)
  }
  const { data } = await client.get<{ templates?: FormTemplateInfo[] }>(FORM_FILL_ENDPOINTS.templates)
  return data.templates || []
}

export async function uploadTemplate(
  templateId: string,
  file: File,
  onProgress?: FormProgressHandler,
): Promise<FormTemplateInfo> {
  if (!LIVE) return mockUploadTemplate(templateId, file)
  const uploaded = await uploadFile(file, onProgress)
  const { data } = await client.post<{ template?: FormTemplateInfo }>(FORM_FILL_ENDPOINTS.uploadTemplate, {
    template_id: templateId,
    path: uploaded.path,
  })
  if (!data.template) throw new Error('模板替换失败：接口未返回模板信息')
  return data.template
}

export async function getModels(): Promise<FormModels> {
  if (!LIVE) {
    await sleep(110)
    return clone(mockModels)
  }
  const { data } = await client.get<FormModels>(FORM_FILL_ENDPOINTS.models)
  return data
}

export async function saveModel(input: FormModelSaveInput): Promise<FormModels> {
  if (!LIVE) return mockSaveModel(input)
  const { data } = await client.post<FormModels>(FORM_FILL_ENDPOINTS.saveModel, input)
  return data
}

export async function addModel(name: string): Promise<FormModels> {
  if (!LIVE) return mockAddModel(name)
  const { data } = await client.post<FormModels>(FORM_FILL_ENDPOINTS.addModel, { name })
  return data
}

export async function activateModel(id: string): Promise<FormModels> {
  if (!LIVE) return mockActivateModel(id)
  const { data } = await client.post<FormModels>(FORM_FILL_ENDPOINTS.activateModel, { id })
  return data
}

export async function testModel(id: string): Promise<ModelTestResult> {
  if (!LIVE) return mockTestModel(id)
  const { data } = await client.post<ModelTestResult>(FORM_FILL_ENDPOINTS.testModel, { id })
  return data
}

export async function getAppSettings(): Promise<FormAppSettings> {
  if (!LIVE) {
    await sleep(80)
    return clone(mockSettings)
  }
  const { data } = await client.get<{ settings?: FormAppSettings | null }>(FORM_FILL_ENDPOINTS.settings)
  return data.settings || { ...mockSettings }
}

export async function saveAppSettings(settings: FormAppSettings): Promise<FormAppSettings> {
  if (!LIVE) {
    await sleep(100)
    Object.assign(mockSettings, settings)
    return clone(mockSettings)
  }
  const { data } = await client.post<{ settings?: FormAppSettings }>(FORM_FILL_ENDPOINTS.settings, { settings })
  return data.settings || settings
}

export async function queryUnits(keyword: string): Promise<UnitQueryResult> {
  if (!LIVE) {
    await sleep(140)
    return mockUnits(keyword)
  }
  const { data } = await client.get<{
    units?: Array<[string, Array<[string, number]>, number]>
    depts?: string[]
  }>(FORM_FILL_ENDPOINTS.units, { params: { kw: keyword } })
  return {
    units: (data.units || []).map(([name, codes, count]) => ({
      name,
      count,
      codes: (codes || []).map(([code, times]) => ({ code, count: times })),
    })),
    depts: data.depts || [],
  }
}

export async function pdfToImages(file: File, dpi: number, pages: string): Promise<FormToolResult> {
  if (!LIVE) return mockPdfToImages(file, pages, dpi)
  const uploaded = await uploadFile(file)
  const body = new FormData()
  body.append('path', uploaded.path)
  body.append('dpi', String(dpi))
  if (pages.trim()) body.append('pages', pages.trim())
  const { data } = await client.post<FormToolResult>(FORM_FILL_ENDPOINTS.pdfToImages, body)
  return data
}

export async function pdfOcr(
  file: File,
  dpi: number,
  pages: string,
  onProgress?: FormProgressHandler,
): Promise<FormToolResult> {
  if (!LIVE) return mockPdfOcr(file, dpi, pages)
  const uploaded = await uploadFile(file)
  const body = new FormData()
  body.append('path', uploaded.path)
  body.append('dpi', String(dpi))
  if (pages.trim()) body.append('pages', pages.trim())
  return runJob<FormToolResult>(FORM_FILL_ENDPOINTS.jobPdfOcr, body, onProgress)
}

export async function imageOcr(
  files: File[],
  onProgress?: FormProgressHandler,
): Promise<FormToolResult> {
  if (!LIVE) return mockImageOcr(files)
  const texts: string[] = []
  for (const [index, file] of files.entries()) {
    const uploaded = await uploadFile(file)
    const body = new FormData()
    body.append('path', uploaded.path)
    onProgress?.(Math.round((index / Math.max(1, files.length)) * 100), `识别第 ${index + 1}/${files.length} 张`)
    const { data } = await client.post<FormToolResult>(FORM_FILL_ENDPOINTS.imageOcr, body)
    if (data.text) texts.push(`【${file.name}】\n${data.text}`)
  }
  onProgress?.(100, '识别完成')
  return { text: texts.join('\n\n') || '未识别到文字' }
}

export async function downloadGeneratedCard(jobId: string): Promise<{ blob: Blob; filename: string }> {
  if (!LIVE) throw new Error('演示模式不会生成真实文件；把 VITE_FORM_FILL_MODE 设为 live 后即可下载信息卡')
  const response = await client.get<Blob>(FORM_FILL_ENDPOINTS.download(jobId), { responseType: 'blob' })
  return readBlob(response as unknown as { data: Blob; headers: Record<string, unknown> })
}

export async function downloadTasksBackup(): Promise<{ blob: Blob; filename: string }> {
  if (!LIVE) {
    await sleep(120)
    const blob = new Blob([JSON.stringify({ tasks: MOCK_TASKS, demo: true }, null, 2)], {
      type: 'application/json;charset=utf-8',
    })
    return { blob, filename: `workbench_tasks_backup_${Date.now()}.json` }
  }
  const response = await client.get<Blob>(FORM_FILL_ENDPOINTS.exportTasks, { responseType: 'blob' })
  return readBlob(response as unknown as { data: Blob; headers: Record<string, unknown> })
}

export function toolDownloadUrl(download: string | undefined): string {
  if (!download) return ''
  if (/^https?:\/\//.test(download)) return download
  return `${BASE_URL}${download.startsWith('/') ? '' : '/'}${download}`
}

export function aiProfileLabel(models: FormModels | null): string {
  const profile = models?.active_profile || models?.profiles.find((item) => item.id === models.active)
  if (!profile) return '未配置模型'
  return `${profile.name} · ${profile.model || '未填模型名'}`
}

export function asParamRecord(params: FormParams | undefined): FormParams {
  const record = asRecord(params)
  const out: FormParams = {}
  for (const key of ['unit_kw', 'project_code', 'date', 'dept', 'use_dept', 'manager', 'user', 'location'] as const) {
    if (typeof record[key] === 'string') out[key] = record[key] as string
  }
  return out
}
