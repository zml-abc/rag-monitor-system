import http from '@/api/http'

export interface ArchiveFileTaskView {
  id: number
  groupName: string
  senderName: string
  fileName: string
  fileExt: string
  fileSize: number
  md5: string
  parseStatus: string
  parsePercent: number
  parseStage: string
  itemCount: number
  missing: string[]
  projectMissing: string[]
  missingText: string
  parseError: string
  formTaskId: string
  notifyStatus: string
  notifyError: string
  notifyText: string
  messageTime?: string
  createdAt: string
  updatedAt: string
}

export interface ArchiveHeldFilesResponse {
  ok: boolean
  count: number
  held: number
  files: ArchiveFileTaskView[]
}

export interface ArchiveFileStats {
  total: number
  pending: number
  downloading: number
  parsing: number
  parsed: number
  error: number
  notified: number
}

export interface ArchiveFilesResponse {
  ok: boolean
  count: number
  files: ArchiveFileTaskView[]
  stats: ArchiveFileStats
}

/** 机器人状态页用的任务进度快照：进行中任务 + 最近完成/失败任务。 */
export interface ArchiveTaskProgressSnapshot {
  active: ArchiveFileTaskView[]
  recent: ArchiveFileTaskView[]
  stats: ArchiveFileStats
}

export interface ArchiveGeneratedForm {
  id: string
  name: string
  templateName: string
  rows: number
  generatedAt: string
  taskId: number
  /** 关联的 backend-python 任务 id：工作台“去修改”按它加载历史解析结果。 */
  formTaskId: string
  groupName: string
  senderName: string
  sourceFileName: string
  sourceLabel: string
  validation?: Record<string, string[]>
}

export interface ArchiveGeneratedFormsResponse {
  ok: boolean
  count: number
  forms: ArchiveGeneratedForm[]
}

export interface ArchiveGenerationException {
  formTaskId: string
  taskName: string
  reason: string
  source: string
  fileTaskId: number | null
  groupName: string
  senderName: string
  fileName: string
  sourceLabel: string
  reportedAt: string
}

export interface ArchiveGenerationExceptionsResponse {
  ok: boolean
  count: number
  exceptions: ArchiveGenerationException[]
}

export async function listArchiveFiles(limit = 50, pendingOnly = false): Promise<ArchiveFilesResponse> {
  const { data } = await http.get<ArchiveFilesResponse>('/wecom/archive/files', {
    params: { limit, pendingOnly },
  })
  return data
}

const ACTIVE_TASK_PRIORITY: Record<string, number> = {
  parsing: 4,
  uploading: 3,
  downloading: 2,
  pending: 1,
}

function isActiveTask(task: ArchiveFileTaskView): boolean {
  return Object.prototype.hasOwnProperty.call(ACTIVE_TASK_PRIORITY, task.parseStatus)
}

function compareActiveTasks(left: ArchiveFileTaskView, right: ArchiveFileTaskView): number {
  const priority = (ACTIVE_TASK_PRIORITY[right.parseStatus] || 0) - (ACTIVE_TASK_PRIORITY[left.parseStatus] || 0)
  if (priority !== 0) return priority
  const percent = Number(right.parsePercent || 0) - Number(left.parsePercent || 0)
  if (percent !== 0) return percent
  return String(right.updatedAt || '').localeCompare(String(left.updatedAt || ''))
}

function compareFinishedTasks(left: ArchiveFileTaskView, right: ArchiveFileTaskView): number {
  const updated = String(right.updatedAt || '').localeCompare(String(left.updatedAt || ''))
  if (updated !== 0) return updated
  return Number(right.id || 0) - Number(left.id || 0)
}

/**
 * 读取机器人当前正在做的群文件解析任务。
 *
 * 常规只取最近 50 条；如果统计显示仍有进行中任务但不在最近 50 条里，
 * 会自动扩大范围再取一次，避免长时间排队的任务从进度条上消失。
 */
export async function getArchiveTaskProgress(): Promise<ArchiveTaskProgressSnapshot> {
  let { data } = await http.get<ArchiveFilesResponse>('/wecom/archive/files', {
    params: { limit: 50 },
    timeout: 8000,
  })
  let files = data.files || []
  let active = files.filter(isActiveTask)
  const stats = data.stats
  const activeFromStats = Number(stats?.pending || 0) + Number(stats?.downloading || 0) + Number(stats?.parsing || 0)

  if (activeFromStats > active.length && files.length >= 50) {
    const expanded = await http.get<ArchiveFilesResponse>('/wecom/archive/files', {
      params: { limit: 200 },
      timeout: 10000,
    })
    data = expanded.data
    files = data.files || []
    active = files.filter(isActiveTask)
  }

  const recent = files
    .filter((task) => task.parseStatus === 'parsed' || task.parseStatus === 'error')
    .slice()
    .sort(compareFinishedTasks)
    .slice(0, 6)

  return {
    active: active.slice().sort(compareActiveTasks),
    recent,
    stats: data.stats,
  }
}

export async function scanArchiveFiles(): Promise<void> {
  await http.post('/wecom/archive/files/scan')
}

export async function retryArchiveFile(id: number): Promise<void> {
  await http.post(`/wecom/archive/files/${id}/retry`)
}

export async function notifyArchiveFile(id: number): Promise<void> {
  await http.post(`/wecom/archive/files/${id}/notify`)
}

export async function listHeldArchiveFiles(limit = 100): Promise<ArchiveHeldFilesResponse> {
  const { data } = await http.get<ArchiveHeldFilesResponse>('/wecom/archive/files/held', {
    params: { limit },
  })
  return data
}

export async function processHeldArchiveFile(id: number): Promise<void> {
  await http.post(`/wecom/archive/files/${id}/process`)
}

export async function dismissHeldArchiveFile(id: number): Promise<void> {
  const { data } = await http.post<{ ok: boolean }>(`/wecom/archive/files/${id}/dismiss`)
  if (!data.ok) throw new Error('这条未处理提示已经不在列表里')
}

export async function listArchiveGeneratedForms(limit = 100): Promise<ArchiveGeneratedFormsResponse> {
  const { data } = await http.get<ArchiveGeneratedFormsResponse>('/wecom/archive/forms', {
    params: { limit },
  })
  return data
}

export async function listArchiveGenerationExceptions(limit = 50): Promise<ArchiveGenerationExceptionsResponse> {
  const { data } = await http.get<ArchiveGenerationExceptionsResponse>(
    '/wecom/archive/generation-exceptions',
    { params: { limit } },
  )
  return data
}

export async function reportArchiveGenerationException(payload: {
  formTaskId: string
  reason: string
  taskName?: string
}): Promise<void> {
  await http.post('/wecom/archive/generation-exceptions/report', payload)
}

export async function resolveArchiveGenerationException(formTaskId: string): Promise<void> {
  await http.post('/wecom/archive/generation-exceptions/resolve', { formTaskId })
}
