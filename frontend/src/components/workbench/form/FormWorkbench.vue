<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import WbIcon from '../WbIcon.vue'
import FormGeneratedPanel from './FormGeneratedPanel.vue'
import FormProgress from './FormProgress.vue'
import { reportArchiveGenerationException, resolveArchiveGenerationException } from '@/api/archive'
import type { ArchiveGeneratedForm } from '@/api/archive'
import {
  FORM_FILL_CLASSIFICATION_URL,
  FORM_FILL_MODE,
  createTask,
  deleteTask,
  downloadGeneratedCard,
  downloadTasksBackup,
  generateCards,
  getAppSettings,
  getTask,
  listTemplates,
  listTasks,
  parseDocument,
  previewCards,
  queryUnits,
  renameTask,
  saveFieldOverride,
  saveItemOverride,
  saveTaskParams,
  uploadFile,
} from '@/api/formFill'
import type {
  CardPreviewResult,
  FileMissingInfo,
  FileParamsMap,
  FormItem,
  FormParams,
  FormTaskSummary,
  FormTemplateInfo,
  GeneratedCard,
  ParseGroup,
  ParsedResult,
  PreviewGroup,
  UnitSuggestion,
} from '@/api/formFillTypes'
import { saveBlob, saveBlobAs } from '@/utils/saveFile'

const PARAM_KEYS = ['unit_kw', 'project_code', 'date', 'dept', 'use_dept', 'manager', 'user', 'location', 'book_name'] as const
const ALLOWED_FILES = '.xlsx,.xls,.pdf,.docx,.txt,.md,.markdown,.png,.jpg,.jpeg,.bmp,.webp,.tif,.tiff,.zip,.rar'

const tasks = ref<FormTaskSummary[]>([])
const activeId = ref('')
const detail = ref<ParsedResult | null>(null)
const preview = ref<CardPreviewResult | null>(null)
const generated = ref<GeneratedCard[]>([])
const params = reactive<FormParams>({})
const fileParams = reactive<FileParamsMap>({})
const perFileBusy = reactive<Record<string, boolean>>({})
const templates = ref<FormTemplateInfo[]>([])
const search = ref('')
const searchInput = ref<HTMLInputElement | null>(null)
const statusFilter = ref('')
const sheet = ref('')
const uploadPath = ref('')
const uploadName = ref('')
const uploadSize = ref(0)
const loadingTasks = ref(false)
const loadingTask = ref(false)
const uploading = ref(false)
const parsing = ref(false)
const previewing = ref(false)
const generating = ref(false)
const uploadPercent = ref<number | null>(null)
const parsePercent = ref<number | null>(null)
const parseStage = ref('')
const previewPercent = ref<number | null>(null)
const previewStage = ref('')
const generatePercent = ref<number | null>(null)
const generateStage = ref('')
const dragOver = ref(false)
const selectedGroupKey = ref('')
const selectedPreviewKey = ref('')
const unitSuggestions = ref<UnitSuggestion[]>([])
const unitDepts = ref<string[]>([])
const paramsStatus = ref('等待上传')
const paramsStale = ref(false)
const previewRowLimit = ref(200)
const logLines = ref<string[]>([])
const notice = ref('')
const fileInput = ref<HTMLInputElement | null>(null)
const centerRef = ref<HTMLElement | null>(null)

const renamingId = ref('')
const renameValue = ref('')
const confirmingId = ref('')

const overrideItem = ref<FormItem | null>(null)
const overrideCls = ref('')
const overrideTemplate = ref('')
const overrideMessage = ref('')
const savingOverride = ref(false)

interface ReviewRow {
  key: string
  name: string
  fields: Array<{ name: string; value: string }>
}
const reviewing = ref(false)
const reviewRows = ref<ReviewRow[]>([])
const reviewMessage = ref('')

let flashTimer: number | undefined
let paramTimer: number | undefined
let unitTimer: number | undefined
let applyingParams = false
let applyingFileParams = false

const activeTask = computed(() => tasks.value.find((task) => task.id === activeId.value) || null)

const filteredTasks = computed(() => {
  const keyword = search.value.trim().toLowerCase()
  return tasks.value.filter((task) => {
    if (statusFilter.value && task.status !== statusFilter.value) return false
    if (!keyword) return true
    return `${task.name} ${task.unit_kw || ''}`.toLowerCase().includes(keyword)
  })
})

function groupKey(group: ParseGroup | PreviewGroup): string {
  return group.template_id || '__pending__'
}

const activeGroup = computed<ParseGroup | null>(() => {
  const groups = detail.value?.groups || []
  return groups.find((group) => groupKey(group) === selectedGroupKey.value) || groups[0] || null
})

const visiblePreviewGroups = computed(() =>
  (preview.value?.groups || []).filter((group) => group.row_count > 0 || group.item_count > 0),
)

const activePreviewGroup = computed<PreviewGroup | null>(() => {
  const groups = visiblePreviewGroups.value
  return groups.find((group) => groupKey(group) === selectedPreviewKey.value) || groups[0] || null
})

const PROJECT_MISSING_FIELDS = ['取得/验收日期', '管理部门', '管理人', '项目代码', '存放地点']

function projectMissingOf(list: string[] | undefined): string[] {
  const source = list || []
  return PROJECT_MISSING_FIELDS.filter((field) =>
    source.some((item) => String(item).replace(/[（(].*$/, '').trim() === field),
  )
}

function buildMissingPromptText(fields: string[]): string {
  if (!fields.length) return ''
  const lines = ['【入库信息卡资料补充】']
  const unit = (params.unit_kw || '').trim()
  if (unit) lines.push(`单位：${unit}`)
  lines.push('请补充以下信息：')
  fields.forEach((field, index) => lines.push(`${index + 1}. ${field}`))
  lines.push(`请按「补充：${fields.map((field) => `${field}=xxx`).join('，')}」的格式回复，谢谢！`)
  return lines.join('\n')
}

const missingDisplay = computed<string[]>(() => projectMissingOf(
  preview.value ? preview.value.missing : detail.value?.missing,
))

function buildPerFilePromptText(): string {
  const pending = perFileInfos.value.filter((file) => file.missing.length)
  if (pending.length <= 1) return ''
  const lines = ['【入库信息卡资料补充】']
  const unit = (params.unit_kw || '').trim()
  if (unit) lines.push(`单位：${unit}`)
  lines.push(`检测到 ${pending.length} 个文件需要补充：`)
  for (const file of pending) {
    lines.push(`【${file.label}】${file.display_name}`)
    lines.push(`缺：${file.missing.join('、')}`)
  }
  lines.push('请按格式回复：')
  for (const file of pending) {
    lines.push(`${file.label}：${file.missing.map((field) => `${field}=xxx`).join('，')}`)
  }
  return lines.join('\n')
}

const missingCopyText = computed(() => buildPerFilePromptText() || buildMissingPromptText(missingDisplay.value))

const FILE_PARAM_FIELDS = [
  { key: 'project_code', label: '项目代码', placeholder: '如 4403 / 21 位' },
  { key: 'date', label: '取得/验收日期', placeholder: 'YYYY-MM-DD' },
  { key: 'dept', label: '管理部门', placeholder: '如 总务处' },
  { key: 'manager', label: '管理人', placeholder: '具体姓名' },
  { key: 'location', label: '存放地点', placeholder: '如 食堂 / 图书室' },
] as const
type FileParamKey = (typeof FILE_PARAM_FIELDS)[number]['key']

function fileParamValues(file: FileMissingInfo): Record<string, string> {
  const values: Record<string, string> = {}
  const source = detail.value?.file_values?.[file.name] || preview.value?.file_values?.[file.name] || {}
  for (const field of FILE_PARAM_FIELDS) {
    const fallback = params[field.key] || ''
    const serverValue = source[field.key] || ''
    values[field.key] = String(fileParams[file.name]?.[field.key] || fallback || serverValue || '')
  }
  return values
}

function localFileMissing(file: FileMissingInfo): string[] {
  const values = fileParamValues(file)
  return FILE_PARAM_FIELDS.filter((field) => !String(values[field.key] || '').trim())
    .map((field) => field.label)
}

const perFileInfos = computed<FileMissingInfo[]>(() => {
  const list = preview.value?.file_missing?.length
    ? preview.value.file_missing
    : detail.value?.file_missing || []
  if (list.length) return list.map((item) => ({ ...item, missing: localFileMissing(item) }))
  return (detail.value?.files || [])
    .filter((item) => item.index && item.name)
    .map((item) => ({
      index: item.index || 0,
      label: item.label || `文件${item.index}`,
      name: item.name,
      display_name: item.display_name || item.name,
      missing: [],
    }))
})

const paramIssues = computed(() => preview.value?.param_issues ?? detail.value?.param_issues ?? [])
const paramCandidates = computed(() => preview.value?.param_candidates ?? detail.value?.param_candidates ?? {})

const previewMissingDisplay = computed<string[]>(() => projectMissingOf(preview.value?.missing))
const previewMissingCopyText = computed(() => buildPerFilePromptText() || buildMissingPromptText(previewMissingDisplay.value))

const previewShownRows = computed(() => (activePreviewGroup.value?.rows || []).slice(0, previewRowLimit.value))

const totalPreviewRows = computed(() => (preview.value?.groups || []).reduce((total, group) => total + group.row_count, 0))

const uploaded = computed(() => Boolean(uploadPath.value || detail.value?.path))
const fileLabel = computed(() => uploadName.value || detail.value?.task_name || activeTask.value?.name || '未选择文件')
const uploadSizeText = computed(() => (uploadSize.value ? formatSize(uploadSize.value) : ''))
const canGenerate = computed(() => Boolean(detail.value?.path || uploadPath.value))

const aiReviewCount = computed(() => {
  const group = activePreviewGroup.value
  if (!group) return 0
  return group.row_ai_fields.reduce((total, fields) => total + fields.length, 0)
})

const availableTemplates = computed(() => templates.value.filter((template) => template.available))

function formatTime(value?: string): string {
  if (!value) return ''
  return value.length >= 16 ? `${value.slice(5, 10)} ${value.slice(11, 16)}` : value
}

function formatSize(size: number): string {
  if (size >= 1024 * 1024) return `${(size / 1024 / 1024).toFixed(1)} MB`
  return `${Math.max(1, Math.round(size / 1024))} KB`
}

function formatNumber(value: string | number | null | undefined): string {
  if (value === null || value === undefined || value === '') return ''
  const number = Number(value)
  if (!Number.isFinite(number)) return String(value)
  return number.toLocaleString('zh-CN', { maximumFractionDigits: 2 })
}

function statusLabel(status: string): string {
  if (status === 'generated') return '已生成'
  if (status === 'parsed') return '已解析'
  return '待上传'
}

function statusClass(status: string): string {
  if (status === 'generated') return 'ok'
  if (status === 'parsed') return 'aqua'
  return 'muted'
}

function taskMeta(task: FormTaskSummary): string {
  if (task.status === 'new') return '等待上传资料'
  const chunks = [`${task.item_count || 0} 项`]
  if (task.missing_count) chunks.push(`缺 ${task.missing_count}`)
  if (task.generated_count) chunks.push(`${task.generated_count} 张卡`)
  return chunks.join(' · ')
}

function flash(message: string): void {
  notice.value = message
  if (flashTimer) window.clearTimeout(flashTimer)
  flashTimer = window.setTimeout(() => {
    notice.value = ''
  }, 3600)
}

function addLog(message: string): void {
  const time = new Date()
  const stamp = `${String(time.getHours()).padStart(2, '0')}:${String(time.getMinutes()).padStart(2, '0')}`
  logLines.value.push(`${stamp}  ${message}`)
  if (logLines.value.length > 60) logLines.value.splice(0, logLines.value.length - 60)
}

async function refreshTasks(selectIfMissing = false): Promise<void> {
  try {
    tasks.value = await listTasks()
    if (selectIfMissing && activeId.value && !tasks.value.some((task) => task.id === activeId.value)) {
      if (tasks.value.length) await selectTask(tasks.value[0].id)
      else resetSelection()
    }
  } catch (error) {
    flash((error as Error).message)
  }
}

function resetSelection(): void {
  activeId.value = ''
  detail.value = null
  preview.value = null
  generated.value = []
  uploadPath.value = ''
  uploadName.value = ''
  uploadSize.value = 0
  sheet.value = ''
  selectedGroupKey.value = ''
  selectedPreviewKey.value = ''
  paramsStatus.value = '等待上传'
  paramsStale.value = false
  applyParams({})
  applyFileParams()
}

function applyParams(next: FormParams | undefined): void {
  applyingParams = true
  for (const key of PARAM_KEYS) {
    params[key] = String(next?.[key] || '')
  }
  applyingParams = false
}

function fileParamsPayload(): FileParamsMap {
  const out: FileParamsMap = {}
  for (const [source, values] of Object.entries(fileParams)) {
    const entry: FormParams = {}
    for (const key of PARAM_KEYS) {
      const value = String(values?.[key] || '').trim()
      if (value) entry[key] = value
    }
    if (Object.keys(entry).length) out[source] = entry
  }
  return out
}

function applyFileParams(next?: FileParamsMap, infos?: Array<{ name?: string }>): void {
  applyingFileParams = true
  for (const key of Object.keys(fileParams)) delete fileParams[key]
  const sources = new Set<string>(Object.keys(next || {}))
  for (const info of infos || []) {
    if (info.name) sources.add(info.name)
  }
  for (const source of sources) {
    const entry: FormParams = {}
    for (const key of PARAM_KEYS) {
      const value = next?.[source]?.[key]
      if (value) entry[key] = String(value)
    }
    fileParams[source] = entry
  }
  applyingFileParams = false
}

function applyFileCandidate(file: FileMissingInfo, key: FileParamKey, value: string): void {
  if (!fileParams[file.name]) fileParams[file.name] = {}
  fileParams[file.name][key] = value
}

function applyDetail(data: ParsedResult): void {
  detail.value = data
  applyParams(data.params)
  applyFileParams(data.file_params, data.file_missing?.length ? data.file_missing : (data.files || []))
  uploadPath.value = data.path || ''
  uploadName.value = data.task_name || activeTask.value?.name || uploadName.value
  uploadSize.value = 0
  sheet.value = data.task_sheet || data.sheet || ''
  generated.value = data.last_jobs || []
  preview.value = null
  selectedPreviewKey.value = ''
  selectedGroupKey.value = data.groups?.length ? groupKey(data.groups[0]) : ''
  paramsStale.value = false
  paramsStatus.value = data.path ? '参数与任务已同步' : '等待上传'
  addLog(
    data.path
      ? `加载「${data.task_name || '当前任务'}」：${data.items.length} 项，${data.groups.length} 套模板`
      : '空白对话，等待上传资料',
  )
}

async function loadTasks(): Promise<void> {
  loadingTasks.value = true
  try {
    tasks.value = await listTasks()
    if (!activeId.value && tasks.value.length) {
      await selectTask(tasks.value[0].id)
    }
  } catch (error) {
    flash((error as Error).message)
  } finally {
    loadingTasks.value = false
  }
}

async function selectTask(id: string): Promise<void> {
  if (!id) return
  activeId.value = id
  loadingTask.value = true
  uploadPath.value = ''
  uploadName.value = ''
  uploadSize.value = 0
  preview.value = null
  generated.value = []
  detail.value = null
  renamingId.value = ''
  confirmingId.value = ''
  try {
    const data = await getTask(id)
    applyDetail(data)
  } catch (error) {
    flash((error as Error).message)
  } finally {
    loadingTask.value = false
  }
}

async function newTask(): Promise<void> {
  try {
    const result = await createTask()
    if (result.tasks?.length) tasks.value = result.tasks
    else await refreshTasks()
    resetSelection()
    activeId.value = result.id || ''
    paramsStatus.value = '新对话 · 等待上传'
    addLog('新建空白对话')
    await nextTick()
    fileInput.value?.focus()
  } catch (error) {
    flash((error as Error).message)
  }
}

function standTask(task: FormTaskSummary): void {
  if (renamingId.value || confirmingId.value) return
  void selectTask(task.id)
}

function renameStart(task: FormTaskSummary): void {
  renamingId.value = task.id
  renameValue.value = task.name
  confirmingId.value = ''
}

async function renameCommit(): Promise<void> {
  const id = renamingId.value
  const name = renameValue.value.trim()
  if (!id || !name) {
    renamingId.value = ''
    return
  }
  try {
    await renameTask(id, name)
    const task = tasks.value.find((item) => item.id === id)
    if (task) task.name = name
    if (detail.value && id === activeId.value) detail.value.task_name = name
    addLog(`重命名对话：${name}`)
  } catch (error) {
    flash((error as Error).message)
  } finally {
    renamingId.value = ''
  }
}

function deleteStart(task: FormTaskSummary): void {
  confirmingId.value = task.id
  renamingId.value = ''
}

async function deleteConfirm(id: string): Promise<void> {
  try {
    await deleteTask(id)
    addLog('删除对话及其生成文件')
    confirmingId.value = ''
    if (activeId.value === id) {
      resetSelection()
      tasks.value = await listTasks()
      if (tasks.value.length) await selectTask(tasks.value[0].id)
    } else {
      await refreshTasks()
    }
  } catch (error) {
    flash((error as Error).message)
  }
}

async function exportBackup(): Promise<void> {
  try {
    const { blob, filename } = await downloadTasksBackup()
    saveBlob(blob, filename)
    flash('任务备份已导出')
  } catch (error) {
    flash((error as Error).message)
  }
}

async function copyText(text: string, label = '已复制'): Promise<void> {
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
  } catch {
    const area = document.createElement('textarea')
    area.value = text
    document.body.appendChild(area)
    area.select()
    try {
      document.execCommand('copy')
    } catch {
      // 浏览器不允许剪贴板时静默失败，下面仍然给出提示
    }
    area.remove()
  }
  flash(label)
}

function openFileDialog(): void {
  if (uploading.value || parsing.value) return
  fileInput.value?.click()
}

function isAllowedFile(file: File): boolean {
  return ALLOWED_FILES.split(',').some((ext) => file.name.toLowerCase().endsWith(ext))
}

async function acceptFile(file: File): Promise<void> {
  if (!isAllowedFile(file)) {
    flash('只支持 xlsx / xls / pdf / docx / txt / md / 图片 / zip / rar')
    return
  }
  uploadName.value = file.name
  uploadSize.value = file.size
  uploadPath.value = ''
  preview.value = null
  generated.value = []
  detail.value = null
  applyFileParams()
  uploading.value = true
  uploadPercent.value = 0
  paramsStatus.value = '正在上传资料…'
  try {
    const uploaded = await uploadFile(file, (percent) => {
      uploadPercent.value = percent
    })
    uploadPath.value = uploaded.path
    uploadName.value = uploaded.name
    uploadSize.value = uploaded.size
    paramsStatus.value = '文件已上传，点击“解析预览”'
    addLog(`上传资料：${uploaded.name}`)
    flash('资料已上传，下一步点「解析预览」')
  } catch (error) {
    paramsStatus.value = '上传失败'
    flash((error as Error).message)
  } finally {
    uploading.value = false
    uploadPercent.value = null
  }
}

async function onFileChange(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (file) await acceptFile(file)
}

async function onDrop(event: DragEvent): Promise<void> {
  dragOver.value = false
  const file = event.dataTransfer?.files?.[0]
  if (file) await acceptFile(file)
}

async function parseNow(): Promise<void> {
  const path = uploadPath.value || detail.value?.path
  if (!path) {
    flash('请先选择或拖入资料')
    return
  }
  parsing.value = true
  parsePercent.value = 0
  parseStage.value = ''
  paramsStatus.value = '正在解析资料…'
  try {
    const result = await parseDocument({
      path,
      filename: uploadName.value || detail.value?.task_name,
      sheet: sheet.value || undefined,
      task_id: activeId.value || undefined,
      params: { ...params },
      file_params: fileParamsPayload(),
    }, (percent, stage) => {
      parsePercent.value = percent
      parseStage.value = stage
    })
    if (result.task_id) activeId.value = result.task_id
    applyDetail(result)
    await refreshTasks(false)
    paramsStatus.value = '解析完成 · 参数与任务已同步'
    flash(`解析完成：源表 ${result.raw_count || 0} 行，物品 ${result.items.length} 项`)
    addLog(`解析完成：${result.items.length} 项，项目参数缺 ${projectMissingOf(result.missing).length} 项`)
  } catch (error) {
    paramsStatus.value = '解析失败'
    flash((error as Error).message)
    addLog(`解析失败：${(error as Error).message}`)
  } finally {
    parsing.value = false
    parsePercent.value = null
  }
}

async function loadUnits(keyword: string): Promise<void> {
  if (!keyword.trim()) {
    unitSuggestions.value = []
    unitDepts.value = []
    return
  }
  try {
    const result = await queryUnits(keyword.trim())
    unitSuggestions.value = result.units
    unitDepts.value = result.depts
  } catch {
    unitSuggestions.value = []
    unitDepts.value = []
  }
}

function applyUnitCode(code: string): void {
  params.project_code = code
  paramsStale.value = true
}

function applyUnitDept(value: string): void {
  const [dept, manager] = value.split(' / ')
  if (dept) params.dept = dept
  if (manager) params.manager = manager
  paramsStale.value = true
}

async function saveParamsNow(): Promise<void> {
  if (!activeId.value) return
  try {
    await saveTaskParams(activeId.value, { ...params }, fileParamsPayload())
    paramsStatus.value = '参数已保存'
  } catch (error) {
    paramsStatus.value = '参数保存失败'
    flash((error as Error).message)
  }
}

function queueParamsSave(): void {
  if (paramTimer) window.clearTimeout(paramTimer)
  paramTimer = window.setTimeout(() => {
    void saveParamsNow()
  }, 700)
}

async function previewNow(): Promise<void> {
  const path = detail.value?.path || uploadPath.value
  if (!path) {
    flash('请先上传并解析资料')
    return
  }
  previewing.value = true
  previewPercent.value = 0
  previewStage.value = ''
  try {
    const settings = await getAppSettings().catch(() => null)
    previewRowLimit.value = Math.max(50, Math.min(2000, Number(settings?.previewRows) || 200))
    const result = await previewCards({
      path,
      filename: uploadName.value || detail.value?.task_name,
      sheet: sheet.value || undefined,
      task_id: activeId.value || undefined,
      params: { ...params },
      file_params: fileParamsPayload(),
    }, (percent, stage) => {
      previewPercent.value = percent
      previewStage.value = stage
    })
    preview.value = result
    applyFileParams(result.file_params || fileParamsPayload(), result.file_missing || [])
    if (detail.value) {
      detail.value.file_params = result.file_params || detail.value.file_params
      detail.value.file_values = result.file_values || detail.value.file_values
      detail.value.file_missing = result.file_missing || detail.value.file_missing
      detail.value.param_issues = result.param_issues || detail.value.param_issues
      detail.value.param_candidates = result.param_candidates || detail.value.param_candidates
    }
    selectedPreviewKey.value = result.groups.length ? groupKey(result.groups[0]) : ''
    paramsStale.value = false
    paramsStatus.value = '预览已更新'
    addLog(`生成前预览：${result.groups.length} 套模板，共 ${totalPreviewRows.value} 行`)
    const missingCount = projectMissingOf(result.missing).length
    flash(missingCount ? `预览完成，仍有 ${missingCount} 项项目参数待补全` : '预览完成，没有项目参数缺项')
  } catch (error) {
    flash((error as Error).message)
    addLog(`预览失败：${(error as Error).message}`)
  } finally {
    previewing.value = false
    previewPercent.value = null
  }
}

async function generateNow(): Promise<void> {
  const path = detail.value?.path || uploadPath.value
  if (!path) {
    flash('请先上传并解析资料')
    return
  }
  generating.value = true
  generatePercent.value = 0
  generateStage.value = ''
  try {
    const result = await generateCards({
      path,
      filename: uploadName.value || detail.value?.task_name,
      sheet: sheet.value || undefined,
      task_id: activeId.value || undefined,
      params: { ...params },
      file_params: fileParamsPayload(),
    }, (percent, stage) => {
      generatePercent.value = percent
      generateStage.value = stage
    })
    generated.value = result.generated || []
    if (detail.value) {
      detail.value.file_params = result.file_params || detail.value.file_params
      detail.value.file_missing = result.file_missing || detail.value.file_missing
      detail.value.file_values = result.file_values || detail.value.file_values
      detail.value.param_issues = result.param_issues || detail.value.param_issues
    }
    if (preview.value) {
      preview.value.file_params = result.file_params || preview.value.file_params
      preview.value.file_missing = result.file_missing || preview.value.file_missing
      preview.value.file_values = result.file_values || preview.value.file_values
      preview.value.param_issues = result.param_issues || preview.value.param_issues
    }
    if (result.task_id) activeId.value = result.task_id
    const generatedTaskId = result.task_id || activeId.value
    if (generatedTaskId) {
      void resolveArchiveGenerationException(generatedTaskId).catch(() => {
        // 异常清理失败不影响生成结果展示
      })
    }
    if (result.generated?.length) {
      paramsStale.value = false
      paramsStatus.value = '信息卡已生成'
    }
    await refreshTasks(false)
    addLog(`生成 ${generated.value.length} 张信息卡`)
    const missingCount = projectMissingOf(result.missing).length
    flash(`已生成 ${generated.value.length} 张信息卡${missingCount ? `，仍有 ${missingCount} 项项目参数待补全` : ''}`)
  } catch (error) {
    const reason = (error as Error).message || '生成失败'
    flash(reason)
    addLog(`生成失败：${reason}`)
    if (activeId.value) {
      void reportArchiveGenerationException({
        formTaskId: activeId.value,
        taskName: detail.value?.task_name || activeTask.value?.name || '',
        reason,
      }).catch(() => {
        // 生成异常上报失败不覆盖前端错误提示
      })
    }
  } finally {
    generating.value = false
    generatePercent.value = null
  }
}

function fileGenerated(file: FileMissingInfo): boolean {
  return generated.value.some((job) => job.source === file.name || job.file_label === file.label)
}

function fileStatus(file: FileMissingInfo): string {
  if (fileGenerated(file)) return '已生成'
  if (file.missing.length) return '待补全'
  return '可生成'
}

async function generateForFile(file: FileMissingInfo): Promise<void> {
  const path = detail.value?.path || uploadPath.value
  if (!path || perFileBusy[file.name]) return
  perFileBusy[file.name] = true
  try {
    const result = await generateCards({
      path,
      filename: uploadName.value || detail.value?.task_name,
      sheet: sheet.value || undefined,
      task_id: activeId.value || undefined,
      params: { ...params },
      file_params: fileParamsPayload(),
      file: file.name,
    })
    const kept = generated.value.filter((job) => job.source !== file.name && job.file_label !== file.label)
    generated.value = [...kept, ...(result.generated || [])]
    if (result.task_id) activeId.value = result.task_id
    if (detail.value) {
      detail.value.file_missing = result.file_missing || detail.value.file_missing
      detail.value.file_values = result.file_values || detail.value.file_values
      detail.value.param_issues = result.param_issues || detail.value.param_issues
    }
    if (preview.value) {
      preview.value.file_missing = result.file_missing || preview.value.file_missing
      preview.value.file_values = result.file_values || preview.value.file_values
      preview.value.param_issues = result.param_issues || preview.value.param_issues
    }
    await refreshTasks(false)
    addLog(`生成 ${file.label}：${result.generated?.length || 0} 张信息卡`)
    flash(result.generated?.length
      ? `${file.label} 已生成 ${result.generated.length} 张信息卡`
      : `${file.label} 没有可生成的信息卡`)
  } catch (error) {
    flash((error as Error).message)
    addLog(`${file.label} 生成失败：${(error as Error).message}`)
  } finally {
    perFileBusy[file.name] = false
  }
}

async function downloadCard(job: GeneratedCard): Promise<void> {
  const filename = job.name || '资产信息卡.xlsx'
  try {
    // 与源码一致：先弹「另存为」选路径，确认后再取文件写入；浏览器不支持时回退默认下载
    const result = await saveBlobAs(
      downloadGeneratedCard(job.id).then((file) => file.blob),
      filename,
      'Excel 信息卡',
      'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      '.xlsx',
    )
    if (result === 'saved') {
      flash('信息卡已保存到所选位置')
      addLog(`保存信息卡：${filename}`)
    } else if (result === 'cancelled') {
      flash('已取消保存')
      addLog('已取消保存信息卡')
    } else {
      flash('当前浏览器不支持选择保存位置，已走默认下载')
      addLog(`浏览器不支持保存位置选择，已默认下载：${filename}`)
    }
  } catch (error) {
    flash((error as Error).message)
    addLog(`下载失败：${(error as Error).message}`)
  }
}

async function loadTemplates(): Promise<void> {
  try {
    templates.value = await listTemplates()
  } catch {
    templates.value = []
  }
}

async function openOverride(item: FormItem): Promise<void> {
  if (!activeId.value) {
    flash('请先解析并保存当前对话')
    return
  }
  overrideItem.value = item
  overrideCls.value = item.cls || ''
  overrideTemplate.value = item.template_id || ''
  overrideMessage.value = '分类须为国标末级（编码-名称）；模板留空则按分类自动判断。'
  if (!templates.value.length) await loadTemplates()
}

function closeOverride(): void {
  overrideItem.value = null
  overrideMessage.value = ''
}

async function saveOverrideNow(): Promise<void> {
  const item = overrideItem.value
  if (!item || !activeId.value) return
  savingOverride.value = true
  const hadPreview = Boolean(preview.value)
  try {
    await saveItemOverride(activeId.value, item.key, overrideCls.value.trim(), overrideTemplate.value)
    overrideItem.value = null
    const data = await getTask(activeId.value)
    applyDetail(data)
    if (hadPreview) await previewNow()
    flash('物品修正已保存')
    addLog(`人工修正：${item.name}`)
  } catch (error) {
    overrideMessage.value = (error as Error).message
  } finally {
    savingOverride.value = false
  }
}

function openReview(): void {
  const group = activePreviewGroup.value
  const id = activeId.value
  if (!group || !id) {
    flash('请先生成前预览')
    return
  }
  const rows: ReviewRow[] = []
  group.rows.forEach((row, index) => {
    const fields = group.row_ai_fields[index] || []
    if (!fields.length) return
    rows.push({
      key: group.row_keys[index] || `row-${index}`,
      name: group.preview[index]?.name || `第 ${index + 1} 行`,
      fields: fields.map((field) => {
        const columnIndex = group.columns.indexOf(field)
        return {
          name: field,
          value: String(columnIndex >= 0 ? row[columnIndex] ?? '' : ''),
        }
      }),
    })
  })
  if (!rows.length) {
    flash('当前模板没有需要复核的 AI 字段')
    return
  }
  reviewRows.value = rows
  reviewMessage.value = '确认后这些字段会作为人工复核结果保存，并重新预览。'
  reviewing.value = true
}

function closeReview(): void {
  reviewing.value = false
  reviewRows.value = []
}

async function saveReviewNow(): Promise<void> {
  if (!activeId.value) return
  const overrides: Record<string, Record<string, string>> = {}
  for (const row of reviewRows.value) {
    overrides[row.key] = overrides[row.key] || {}
    for (const field of row.fields) overrides[row.key][field.name] = field.value
  }
  try {
    await saveFieldOverride(activeId.value, overrides)
    reviewing.value = false
    await previewNow()
    addLog('保存 AI 提取字段复核结果')
    flash('AI 字段复核已保存')
  } catch (error) {
    reviewMessage.value = (error as Error).message
  }
}

function validationCount(job: GeneratedCard): number {
  return Object.values(job.validation || {}).reduce((total, list) => total + (list?.length || 0), 0)
}

function isAiField(group: PreviewGroup | null, rowIndex: number, column: string | undefined): boolean {
  if (!group || !column) return false
  return (group.row_ai_fields[rowIndex] || []).includes(column)
}

watch(
  params,
  () => {
    if (applyingParams) return
    paramsStale.value = true
    paramsStatus.value = '参数已变更 · 需重新预览'
    queueParamsSave()
  },
  { deep: true, flush: 'sync' },
)

watch(
  fileParams,
  () => {
    if (applyingFileParams) return
    paramsStale.value = true
    paramsStatus.value = '文件参数已变更 · 需重新预览'
    queueParamsSave()
  },
  { deep: true, flush: 'sync' },
)

watch(
  () => params.unit_kw,
  (value) => {
    if (unitTimer) window.clearTimeout(unitTimer)
    unitTimer = window.setTimeout(() => {
      void loadUnits(value || '')
    }, 320)
  },
)

onMounted(async () => {
  await Promise.all([loadTemplates(), loadTasks()])
  if (!tasks.value.length) paramsStatus.value = '还没有对话 · 从新建开始'
})

onBeforeUnmount(() => {
  if (flashTimer) window.clearTimeout(flashTimer)
  if (paramTimer) window.clearTimeout(paramTimer)
  if (unitTimer) window.clearTimeout(unitTimer)
})

function applySearch(keyword: string): void {
  search.value = keyword
  void nextTick(() => searchInput.value?.focus())
}

async function openTaskById(id: string): Promise<void> {
  if (!id) return
  search.value = ''
  statusFilter.value = ''
  try {
    tasks.value = await listTasks()
  } catch {
    // 即使任务列表读取失败，仍尝试打开指定任务并保留真实错误提示
  }
  await selectTask(id)
}

/**
 * 从「已生成表单」点“去修改”：
 * 按关联的 Python 任务 id 载入历史解析结果、人工修正与参数，并自动回显一次预览；
 * 只导入、不改文件，不会自动生成，修改完成后由用户手动点「生成信息卡」。
 */
async function openGeneratedForEdit(item: ArchiveGeneratedForm): Promise<void> {
  if (!item.formTaskId) {
    flash('这条生成记录没有关联可修改的解析任务')
    return
  }
  if (loadingTask.value) return
  await openTaskById(item.formTaskId)
  if (detail.value?.task_id !== item.formTaskId) return
  // 回显生成前预览，便于直接复核 AI 字段或修改物品分类/模板；这一步仍然是只读预览
  await previewNow()
  void nextTick(() => centerRef.value?.scrollTo({ top: 0, behavior: 'smooth' }))
  flash('已导入历史解析信息，修改后请点击「生成信息卡」')
  addLog(`从已生成表单进入修改：${detail.value?.task_name || item.name}`)
}

defineExpose({ applySearch, openTaskById })
</script>

<template>
  <div class="form-workbench">
    <aside class="panel glass form-task-panel" aria-label="对话与任务">
      <div class="form-task-head">
        <div>
          <div class="panel-title">对话 / 任务</div>
          <div class="panel-sub">tasks · local</div>
        </div>
        <button type="button" class="form-mini primary" @click="newTask">
          <WbIcon name="plus" :size="10" />
          新建
        </button>
      </div>

      <div class="form-search">
        <WbIcon name="search" :size="11" />
        <input
          ref="searchInput"
          v-model="search"
          type="text"
          placeholder="搜索名称 / 单位…"
          aria-label="搜索对话"
        />
      </div>

      <div class="form-task-tools">
        <select v-model="statusFilter" class="form-select form-select-sm" aria-label="任务状态筛选">
          <option value="">全部状态</option>
          <option value="new">待上传</option>
          <option value="parsed">已解析</option>
          <option value="generated">已生成</option>
        </select>
        <button type="button" class="form-icon-btn" title="导出任务备份" aria-label="导出任务备份" @click="exportBackup">
          <WbIcon name="download" :size="12" />
        </button>
      </div>

      <div class="form-task-list" :class="{ loading: loadingTasks }">
        <div
          v-for="task in filteredTasks"
          :key="task.id"
          class="form-task-item"
          :class="{ active: task.id === activeId }"
          role="button"
          tabindex="0"
          @click="standTask(task)"
          @keydown.enter.prevent="standTask(task)"
        >
          <div class="fti-top">
            <span class="fti-title" :title="task.name">{{ task.name }}</span>
            <span class="fti-status" :class="statusClass(task.status)"><i></i>{{ statusLabel(task.status) }}</span>
          </div>
          <div class="fti-meta">
            <span>{{ formatTime(task.updated) }}</span>
            <span class="fti-sep">·</span>
            <span>{{ taskMeta(task) }}</span>
          </div>

          <div class="fti-actions">
            <button type="button" class="fti-action" title="重命名" @click.stop="renameStart(task)">
              <WbIcon name="pen" :size="10" />
            </button>
            <button type="button" class="fti-action" title="删除对话" @click.stop="deleteStart(task)">
              <WbIcon name="trash" :size="10" />
            </button>
          </div>

          <div v-if="renamingId === task.id" class="fti-rename" @click.stop>
            <input v-model="renameValue" type="text" aria-label="对话名称" @keydown.enter.prevent="renameCommit" @keydown.esc="renamingId = ''" />
            <button type="button" @click="renameCommit">确定</button>
            <button type="button" class="muted" @click="renamingId = ''">取消</button>
          </div>

          <div v-if="confirmingId === task.id" class="fti-confirm" @click.stop>
            <span>删除这个对话？</span>
            <button type="button" class="danger" @click="deleteConfirm(task.id)">删除</button>
            <button type="button" class="muted" @click="confirmingId = ''">取消</button>
          </div>
        </div>

        <div v-if="!filteredTasks.length && !loadingTasks" class="empty-state">
          <span class="empty-dot" aria-hidden="true"></span>
          <span>还没有匹配的对话。拖入资料或新建一个对话开始。</span>
        </div>
      </div>

      <div class="form-task-foot">
        <span>{{ filteredTasks.length }} 个对话</span>
        <span>{{ FORM_FILL_MODE === 'mock' ? '本机演示' : '本机保存' }}</span>
      </div>
    </aside>

    <div ref="centerRef" class="form-center">
      <section class="panel glass form-card upload-card" :class="{ compact: uploaded }">
        <div class="form-card-head">
          <div class="form-step">01</div>
          <div class="form-card-copy">
            <div class="panel-title">上传学校资料</div>
            <div class="panel-sub">upload · 压缩包 / 清单 / PDF / 图片</div>
          </div>
          <span class="ftag" :class="uploaded ? 'ok' : 'muted'">
            <i></i>{{ uploading ? '上传中' : uploaded ? '已上传' : '待上传' }}
          </span>
        </div>

        <div
          class="form-drop"
          :class="{ filled: uploaded, dragging: dragOver, busy: uploading }"
          role="button"
          tabindex="0"
          @click="openFileDialog"
          @keydown.enter.prevent="openFileDialog"
          @dragover.prevent="dragOver = true"
          @dragleave.prevent="dragOver = false"
          @drop.prevent="onDrop"
        >
          <div class="form-drop-icon">
            <WbIcon name="upload" :size="17" />
          </div>
          <div class="form-drop-copy">
            <div class="form-drop-title">
              {{ uploading ? '正在上传资料…' : uploaded ? fileLabel : '把压缩包或清单拖到这里' }}
            </div>
            <div class="form-drop-hint">
              {{
                uploading
                  ? '请稍候，上传完成后点「解析预览」'
                  : uploaded
                    ? `${uploadSizeText ? uploadSizeText + ' · ' : ''}已保存到本机工作目录`
                    : '支持企业微信直接拖入，也可以点击选择文件'
              }}
            </div>
          </div>
          <span class="form-drop-action">{{ uploading ? '上传中' : uploaded ? '重新上传' : '选择文件' }}</span>
        </div>
        <div v-if="uploading" class="form-upload-progress">
          <FormProgress :active="uploading" label="上传" :percent="uploadPercent" />
        </div>
        <input
          ref="fileInput"
          class="form-file-input"
          type="file"
          :accept="ALLOWED_FILES"
          tabindex="-1"
          @change="onFileChange"
        />

        <div class="form-parse-row">
          <label class="form-inline-field">
            <span>工作表</span>
            <select v-model="sheet" class="form-select form-select-sm" :disabled="!detail?.sheets?.length">
              <option value="">（自动选第一个工作表）</option>
              <option v-for="name in detail?.sheets || []" :key="name" :value="name">{{ name }}</option>
            </select>
          </label>
          <button type="button" class="primary-btn form-main-btn" :disabled="parsing || uploading" @click="parseNow">
            {{ parsing ? '解析中…' : '解析预览' }}
          </button>
          <FormProgress :active="parsing" label="已解析" :percent="parsePercent" :stage="parseStage" />
          <span class="form-hint">有表头 / 无表头均可；自动识别名称、规格、数量、单价、分类等列，相同物品自动合并数量。</span>
        </div>
      </section>

      <section class="panel glass form-card">
        <div class="form-card-head">
          <div class="form-step">02</div>
          <div class="form-card-copy">
            <div class="panel-title">识别结果</div>
            <div class="panel-sub">parse · groups · missing</div>
          </div>
          <span v-if="detail?.path" class="ftag ok"><i></i>已解析 {{ detail.items.length }} 项</span>
          <span v-else class="ftag muted"><i></i>等待解析</span>
        </div>

        <div v-if="loadingTask" class="form-loading">正在加载对话…</div>

        <template v-else-if="detail?.path">
          <div class="form-stats">
            <span class="ftag ok">源表识别 {{ detail.raw_count || 0 }} 行</span>
            <span class="ftag ok">物品 {{ detail.items.length }} 项（已合并数量）</span>
            <span v-if="detail.fee_rows?.length" class="ftag warn">已平摊费用 {{ detail.fee_rows.length }} 项</span>
            <span v-if="detail.bundles?.length" class="ftag warn">已捆绑设备 {{ detail.bundles.length }} 项</span>
            <span class="ftag" :class="detail.warnings.length ? 'warn' : 'ok'">警告 {{ detail.warnings.length }}</span>
            <span class="ftag muted">文件 {{ detail.files.length }} 个</span>
          </div>

          <div v-if="missingDisplay.length" class="form-missing">
            <div class="form-missing-head">
              <span class="form-missing-title">待补全 {{ missingDisplay.length }} 项</span>
              <button type="button" class="form-copy-btn" @click="copyText(missingCopyText, '缺项清单已复制')">
                <WbIcon name="copy" :size="10" />一键复制
              </button>
            </div>
            <div class="form-missing-list">
              <span v-for="item in missingDisplay" :key="item" class="form-missing-chip">{{ item }}</span>
            </div>
            <div class="form-missing-note">
              {{ preview ? '缺项来自当前预览；补齐项目参数后重新预览即可更新。' : '缺项来自上次解析；补齐「项目参数」后重新预览即可更新。' }}
            </div>
          </div>

          <div class="form-group-pills" role="tablist" aria-label="模板分组">
            <button
              v-for="group in detail.groups"
              :key="groupKey(group)"
              type="button"
              class="form-pill"
              :class="{ active: groupKey(group) === (activeGroup ? groupKey(activeGroup) : '') }"
              role="tab"
              :aria-selected="groupKey(group) === (activeGroup ? groupKey(activeGroup) : '')"
              @click="selectedGroupKey = groupKey(group)"
            >
              {{ group.template_name }}
              <span>{{ group.item_count ?? group.preview.length }}</span>
              <i v-if="!group.available" class="pill-warn" aria-hidden="true"></i>
            </button>
            <span v-if="activeGroup" class="form-group-meta">
              信息卡 {{ activeGroup.row_count ?? activeGroup.preview.length }} 行
            </span>
          </div>

          <div v-if="activeGroup && !activeGroup.available" class="form-error-line">
            {{ activeGroup.error || '模板不可用' }}
          </div>

          <div class="ftable-wrap form-items-table">
            <table class="ftable">
              <thead>
                <tr>
                  <th class="num">#</th>
                  <th>来源文件</th>
                  <th>资产名称</th>
                  <th>规格型号</th>
                  <th>品牌</th>
                  <th class="num">数量</th>
                  <th>单位</th>
                  <th class="num">原值（元）</th>
                  <th>资产分类</th>
                  <th class="form-item-missing-head">缺失</th>
                  <th>修正</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="(item, index) in activeGroup?.preview || []" :key="item.key">
                  <td class="num mono">{{ index + 1 }}</td>
                  <td class="ellipsis" :title="item.source">{{ item.source || '-' }}</td>
                  <td class="ellipsis strong" :title="item.name">{{ item.name }}</td>
                  <td class="ellipsis" :title="item.spec">{{ item.spec || '-' }}</td>
                  <td>{{ item.brand || '-' }}</td>
                  <td class="num">{{ item.qty ?? '' }}</td>
                  <td>{{ item.unit || '' }}</td>
                  <td class="num">{{ formatNumber(item.value) }}</td>
                  <td class="ellipsis" :title="item.cls">{{ item.cls || '待判定' }}</td>
                  <td class="form-item-missing-cell">
                    <div
                      v-if="item.missing?.length"
                      class="form-item-missing-tags"
                      :title="item.missing.join('、')"
                    >
                      <span v-for="field in item.missing" :key="field" class="ftag warn form-item-missing-chip">
                        {{ field }}
                      </span>
                    </div>
                    <span v-else class="ftag ok">完整</span>
                  </td>
                  <td>
                    <button type="button" class="form-link-btn" @click="openOverride(item)">修正</button>
                  </td>
                </tr>
                <tr v-if="!activeGroup?.preview.length">
                  <td colspan="11" class="form-table-empty">没有识别到物品行</td>
                </tr>
              </tbody>
            </table>
          </div>

          <div class="form-folds">
            <details v-if="detail.files.length" class="form-fold">
              <summary>文件解析情况（{{ detail.files.length }} 个文件）</summary>
              <div class="form-file-list">
                <div v-for="file in detail.files" :key="file.name" class="form-file-row">
                  <span class="form-file-name">{{ file.name }}</span>
                  <span class="ftag" :class="file.status === 'ok' ? 'ok' : file.status === 'error' ? 'err' : 'muted'">
                    {{ file.kind }} · {{ file.status === 'ok' ? '已识别' : file.status }}
                  </span>
                  <span class="form-file-note">{{ file.reason }}</span>
                </div>
              </div>
            </details>

            <details v-if="detail.warnings.length" class="form-fold">
              <summary>解析告警（{{ detail.warnings.length }}）</summary>
              <ul class="form-fold-list">
                <li v-for="warning in detail.warnings" :key="warning">{{ warning }}</li>
              </ul>
            </details>

            <details v-if="detail.header_row || detail.mapping" class="form-fold">
              <summary>列映射 / 表头</summary>
              <pre class="form-pre">{{ JSON.stringify({ header_row: detail.header_row, mapping: detail.mapping }, null, 2) }}</pre>
            </details>
          </div>
        </template>

        <div v-else class="empty-state form-empty">
          <span class="empty-dot" aria-hidden="true"></span>
          <span>还没有解析结果。上传资料后点「解析预览」，这里会按资产信息卡模板分组显示物品、缺项与文件解析情况。</span>
        </div>
      </section>

      <section class="panel glass form-card">
        <div class="form-card-head">
          <div class="form-step">03</div>
          <div class="form-card-copy">
            <div class="panel-title">项目参数</div>
            <div class="panel-sub">unit · project code · department · date · location</div>
          </div>
          <span class="ftag" :class="paramsStale ? 'warn' : detail?.path ? 'ok' : 'muted'">
            <i></i>{{ paramsStale ? '参数已变更' : paramsStatus }}
          </span>
        </div>

        <div class="form-fields">
          <label class="form-field">
            <span>单位关键字</span>
            <input v-model="params.unit_kw" type="text" placeholder="如：示例小学 / 示例中学" />
          </label>
          <label class="form-field">
            <span>项目代码</span>
            <input v-model="params.project_code" type="text" placeholder="21 位 或 4403" />
          </label>
          <label class="form-field">
            <span>取得 / 验收日期</span>
            <input v-model="params.date" type="date" />
          </label>
          <label class="form-field">
            <span>管理部门</span>
            <input v-model="params.dept" type="text" placeholder="教学部 / 后勤部" />
          </label>
          <label class="form-field">
            <span>使用部门</span>
            <input v-model="params.use_dept" type="text" placeholder="留空同管理部门" />
          </label>
          <label class="form-field">
            <span>管理人</span>
            <input v-model="params.manager" type="text" placeholder="具体姓名" />
          </label>
          <label class="form-field">
            <span>使用人</span>
            <input v-model="params.user" type="text" placeholder="公用" />
          </label>
          <label class="form-field">
            <span>存放地点</span>
            <input v-model="params.location" type="text" placeholder="图书室 / 厨房" />
          </label>
          <label class="form-field">
            <span>图书汇总名称（可选）</span>
            <input v-model="params.book_name" type="text" placeholder="留空默认：图书" />
          </label>
        </div>

        <div v-if="unitSuggestions.length || unitDepts.length" class="form-unit-hints">
          <div v-for="unit in unitSuggestions" :key="unit.name" class="form-unit-row">
            <span class="form-unit-name">{{ unit.name }}</span>
            <span class="form-unit-meta">历史资产 {{ unit.count }}</span>
            <button
              v-for="code in unit.codes"
              :key="code.code"
              type="button"
              class="form-code"
              @click="applyUnitCode(code.code)"
            >
              {{ code.code }} <em>×{{ code.count }}</em>
            </button>
          </div>
          <div v-if="unitDepts.length" class="form-dept-row">
            <span>历史部门 / 管理人：</span>
            <button v-for="dept in unitDepts" :key="dept" type="button" @click="applyUnitDept(dept)">{{ dept }}</button>
          </div>
        </div>

        <div v-if="paramIssues.length" class="form-param-issues">
          <div v-for="(issue, index) in paramIssues" :key="index" class="form-param-issue">
            <span class="ftag err">{{ issue.file_label || issue.file || '参数' }}</span>
            {{ issue.message }}
          </div>
        </div>

        <details v-if="perFileInfos.length" class="form-per-files" open>
          <summary>按文件补充参数（{{ perFileInfos.length }} 个文件）</summary>
          <div v-for="file in perFileInfos" :key="file.name" class="form-per-file">
            <div class="form-per-file-head">
              <strong>{{ file.label }} · {{ file.display_name }}</strong>
              <span
                class="ftag"
                :class="fileStatus(file) === '已生成' ? 'ok' : fileStatus(file) === '待补全' ? 'warn' : 'muted'"
              >{{ fileStatus(file) }}</span>
              <span v-if="file.missing.length" class="form-per-file-missing">缺：{{ file.missing.join('、') }}</span>
            </div>
            <div class="form-fields form-per-file-fields">
              <label v-for="field in FILE_PARAM_FIELDS" :key="field.key" class="form-field">
                <span>
                  {{ field.label }}
                  <em v-if="paramCandidates[file.name]?.[field.key]" class="form-candidate-note">
                    建议：{{ paramCandidates[file.name]?.[field.key] }}
                  </em>
                </span>
                <input
                  v-model="fileParams[file.name][field.key]"
                  :type="field.key === 'date' ? 'date' : 'text'"
                  :placeholder="field.placeholder"
                />
                <button
                  v-if="paramCandidates[file.name]?.[field.key]"
                  type="button"
                  class="form-link-btn"
                  @click="applyFileCandidate(file, field.key, paramCandidates[file.name]![field.key]!)"
                >采用建议</button>
              </label>
            </div>
            <div class="form-per-file-foot">
              <span class="form-hint">留空继承上面的项目参数</span>
              <button
                type="button"
                class="ghost-btn"
                :disabled="perFileBusy[file.name] || fileStatus(file) === '待补全'"
                @click="generateForFile(file)"
              >{{ perFileBusy[file.name] ? '生成中…' : '生成此文件信息卡' }}</button>
            </div>
          </div>
        </details>

        <div class="form-params-foot">
          <a class="form-hint-link" :href="FORM_FILL_CLASSIFICATION_URL" target="_blank" rel="noreferrer">
            下载资产分类清单.xlsx
          </a>
          <span class="form-hint">参数会自动保存；使用部门留空时同管理部门，使用人一般填「公用」。</span>
        </div>
      </section>

      <section class="panel glass form-card">
        <div class="form-card-head">
          <div class="form-step">04</div>
          <div class="form-card-copy">
            <div class="panel-title">预览与生成</div>
            <div class="panel-sub">preview · generate · validate</div>
          </div>
          <span class="ftag" :class="generated.length ? 'ok' : paramsStale ? 'warn' : 'muted'">
            <i></i>{{ generated.length ? `已生成 ${generated.length} 张` : '待生成' }}
          </span>
        </div>

        <div class="form-action-row">
          <button type="button" class="ghost-btn form-main-btn" :disabled="!canGenerate || previewing" @click="previewNow">
            {{ previewing ? '预览中…' : '预览信息卡' }}
          </button>
          <FormProgress :active="previewing" label="已预览" :percent="previewPercent" :stage="previewStage" />
          <button type="button" class="primary-btn form-main-btn" :disabled="!canGenerate || generating" @click="generateNow">
            {{ generating ? '生成中…' : '生成信息卡' }}
          </button>
          <FormProgress :active="generating" label="已生成" :percent="generatePercent" :stage="generateStage" />
          <span class="form-hint">先预览核对，再生成。模板样式不变，只把最终值写进单元格。</span>
        </div>

        <template v-if="preview">
          <div class="form-group-pills">
            <button
              v-for="group in visiblePreviewGroups"
              :key="groupKey(group)"
              type="button"
              class="form-pill"
              :class="{ active: activePreviewGroup && groupKey(group) === groupKey(activePreviewGroup) }"
              @click="selectedPreviewKey = groupKey(group)"
            >
              {{ group.template_name }}
              <span>{{ group.row_count }}</span>
            </button>
            <span class="form-group-meta">共 {{ totalPreviewRows }} 行 · 不写文件</span>
          </div>

          <div v-if="previewMissingDisplay.length" class="form-missing">
            <div class="form-missing-head">
              <span class="form-missing-title">生成前待补全 {{ previewMissingDisplay.length }} 项</span>
              <button type="button" class="form-copy-btn" @click="copyText(previewMissingCopyText, '缺项清单已复制')">
                <WbIcon name="copy" :size="10" />一键复制
              </button>
            </div>
            <div class="form-missing-list">
              <span v-for="item in previewMissingDisplay" :key="item" class="form-missing-chip">{{ item }}</span>
            </div>
          </div>

          <div class="ftable-wrap form-preview-table">
            <table v-if="activePreviewGroup" class="ftable">
              <thead>
                <tr>
                  <th v-for="column in activePreviewGroup?.columns || []" :key="column">{{ column }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="(row, rowIndex) in previewShownRows" :key="activePreviewGroup?.row_keys[rowIndex] || rowIndex">
                  <td
                    v-for="(value, columnIndex) in row"
                    :key="columnIndex"
                    :class="{
                      empty: value === null || value === '',
                      ai: isAiField(activePreviewGroup, rowIndex, activePreviewGroup?.columns[columnIndex]),
                      num: typeof value === 'number',
                    }"
                    :title="String(value ?? '')"
                  >
                    {{ value === null || value === '' ? '' : formatNumber(value) }}
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <div class="form-preview-foot">
            <span v-if="activePreviewGroup">
              {{ activePreviewGroup.template_name }} · {{ activePreviewGroup.row_count }} 行
              <template v-if="activePreviewGroup.row_count > previewRowLimit">
                （仅显示前 {{ previewRowLimit }} 行）
              </template>
            </span>
            <span class="form-legend">
              <i class="legend-empty"></i>待补全
              <i class="legend-ai"></i>AI 提取需复核
            </span>
            <span class="form-scroll-hint">横向滚动查看完整字段</span>
            <button v-if="aiReviewCount" type="button" class="tool-btn" @click="openReview">
              复核 AI 字段 {{ aiReviewCount }}
            </button>
          </div>
        </template>

        <div v-else class="empty-state form-empty compact">
          <span class="empty-dot" aria-hidden="true"></span>
          <span>还没有生成前预览。点「预览信息卡」后，这里会展示每套模板的最终行、空单元格和 AI 提取字段。</span>
        </div>

        <div v-if="generated.length" class="form-generated">
          <div class="form-generated-head">
            <span>
              已生成 {{ generated.length }} 张信息卡
              <em v-if="FORM_FILL_MODE === 'mock'" class="form-gen-demo">演示模式 · 不写文件</em>
            </span>
            <span>{{ generated.reduce((total, job) => total + (job.rows || 0), 0) }} 行</span>
          </div>
          <div v-for="job in generated" :key="job.id" class="form-gen-row">
            <div class="form-gen-icon"><WbIcon name="file" :size="14" /></div>
            <div class="form-gen-main">
              <div class="form-gen-name" :title="job.name">{{ job.name }}</div>
              <div class="form-gen-meta">
                {{ job.template_name || '信息卡' }} · 写入 {{ job.rows || 0 }} 行 ·
                {{ job.missing?.length ? `缺 ${job.missing.length} 项` : '无缺项' }}
              </div>
            </div>
            <span class="ftag" :class="validationCount(job) ? 'warn' : 'ok'">
              {{ validationCount(job) ? `校验问题 ${validationCount(job)}` : '校验通过' }}
            </span>
            <button type="button" class="tool-btn" title="下载时弹出保存位置选择（另存为）" @click="downloadCard(job)">
              <WbIcon name="download" :size="10" />
              下载
            </button>
          </div>
          <div v-if="generated.some((job) => Object.keys(job.validation || {}).length)" class="form-validation">
            <details v-for="job in generated.filter((item) => Object.keys(item.validation || {}).length)" :key="`v-${job.id}`">
              <summary>{{ job.name }} 的校验问题</summary>
              <ul class="form-fold-list">
                <li v-for="(issues, field) in job.validation || {}" :key="field">{{ field }}：{{ issues.join('；') }}</li>
              </ul>
            </details>
          </div>
        </div>
      </section>

      <details class="panel glass form-log-card">
        <summary>
          <span>工作日志</span>
          <span class="form-group-meta">{{ logLines.length }} 条</span>
        </summary>
        <div class="form-log">
          <div v-for="(line, index) in logLines.slice(-16)" :key="index">{{ line }}</div>
          <div v-if="!logLines.length" class="form-hint">操作记录会显示在这里。</div>
        </div>
      </details>

      <div v-if="notice" class="form-toast" role="status">{{ notice }}</div>
    </div>

    <FormGeneratedPanel @edit="openGeneratedForEdit" />

  <div v-if="overrideItem" class="form-mask" @click.self="closeOverride">
    <div class="form-modal" role="dialog" aria-modal="true" aria-label="人工修正物品">
      <div class="form-modal-head">
        <div>
          <div class="panel-title">人工修正</div>
          <div class="panel-sub">item override</div>
        </div>
        <button type="button" class="form-close" aria-label="关闭" @click="closeOverride">×</button>
      </div>
      <div class="form-modal-item" :title="overrideItem.name">{{ overrideItem.name }}</div>
      <label class="form-field">
        <span>资产分类（国标末级，编码-名称）</span>
        <input v-model="overrideCls" type="text" placeholder="如 A04010101-书籍、课本" />
      </label>
      <label class="form-field">
        <span>套用模板</span>
        <select v-model="overrideTemplate" class="form-select">
          <option value="">按资产分类自动判断</option>
          <option v-for="template in availableTemplates" :key="template.id" :value="template.id">
            {{ template.display }}
          </option>
        </select>
      </label>
      <div class="form-modal-note">{{ overrideMessage }}</div>
      <div class="form-modal-actions">
        <button type="button" class="ghost-btn" @click="closeOverride">取消</button>
        <button type="button" class="primary-btn" :disabled="savingOverride" @click="saveOverrideNow">
          {{ savingOverride ? '保存中…' : '保存修正' }}
        </button>
      </div>
    </div>
  </div>

  <div v-if="reviewing" class="form-mask" @click.self="closeReview">
    <div class="form-modal form-modal-wide" role="dialog" aria-modal="true" aria-label="复核 AI 字段">
      <div class="form-modal-head">
        <div>
          <div class="panel-title">复核 AI 提取字段</div>
          <div class="panel-sub">ai fields · human review</div>
        </div>
        <button type="button" class="form-close" aria-label="关闭" @click="closeReview">×</button>
      </div>
      <div class="form-review-list">
        <div v-for="row in reviewRows" :key="row.key" class="form-review-block">
          <div class="form-review-name">{{ row.name }}</div>
          <div class="form-review-fields">
            <label v-for="field in row.fields" :key="field.name" class="form-field">
              <span>{{ field.name }}</span>
              <input v-model="field.value" type="text" />
            </label>
          </div>
        </div>
      </div>
      <div class="form-modal-note">{{ reviewMessage }}</div>
      <div class="form-modal-actions">
        <button type="button" class="ghost-btn" @click="closeReview">取消</button>
        <button type="button" class="primary-btn" @click="saveReviewNow">保存并重新预览</button>
      </div>
    </div>
  </div>
  </div>
</template>
