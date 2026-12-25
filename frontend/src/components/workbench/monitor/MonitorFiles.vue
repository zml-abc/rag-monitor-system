<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElNotification } from 'element-plus'
import {
  listArchiveFiles,
  notifyArchiveFile,
  retryArchiveFile,
  scanArchiveFiles,
  type ArchiveFileStats,
  type ArchiveFileTaskView,
} from '@/api/archive'

const files = ref<ArchiveFileTaskView[]>([])
const stats = ref<ArchiveFileStats | null>(null)
const loading = ref(true)
const error = ref('')
const busyId = ref<number | null>(null)
const scanning = ref(false)
let timer: number | undefined
let polling = false

const PARSE_LABEL: Record<string, string> = {
  pending: '等待下载',
  downloading: '下载中',
  uploading: '上传中',
  parsing: '解析中',
  parsed: '已解析',
  out_of_scope: '不在解析范围',
  error: '解析失败',
  ignored: '已忽略',
  held: '待人工处理',
}
const NOTIFY_LABEL: Record<string, string> = {
  pending: '待提示',
  sent: '已群内提示',
  error: '提示失败',
  skipped: '已跳过提示',
}

const hasFiles = computed(() => files.value.length > 0)

async function load(showLoading = false): Promise<void> {
  if (polling) return
  polling = true
  if (showLoading) loading.value = true
  try {
    const data = await listArchiveFiles(100)
    files.value = data.files || []
    stats.value = data.stats || null
    error.value = ''
  } catch {
    error.value = '群文件任务读取失败，请检查后端或 Python 自动表单服务。'
  } finally {
    polling = false
    if (showLoading) loading.value = false
  }
}

async function scan(): Promise<void> {
  scanning.value = true
  try {
    await scanArchiveFiles()
    await load(false)
  } catch {
    ElNotification({ title: '扫描失败', message: '群文件任务扫描接口异常', type: 'warning' })
  } finally {
    scanning.value = false
  }
}

async function retry(task: ArchiveFileTaskView): Promise<void> {
  busyId.value = task.id
  try {
    await retryArchiveFile(task.id)
    await load(false)
    ElNotification({ title: '已重新提交', message: `《${task.fileName}》开始重新下载解析`, type: 'success' })
  } catch {
    ElNotification({ title: '重试失败', message: '请检查后端服务状态', type: 'warning' })
  } finally {
    busyId.value = null
  }
}

async function notify(task: ArchiveFileTaskView): Promise<void> {
  busyId.value = task.id
  try {
    await notifyArchiveFile(task.id)
    await load(false)
    ElNotification({ title: '已触发群内提示', message: `《${task.fileName}》的缺项提示已提交发送`, type: 'success' })
  } catch {
    ElNotification({ title: '提示发送失败', message: '请检查机器人长连接状态', type: 'warning' })
  } finally {
    busyId.value = null
  }
}

function statusLabel(status: string): string {
  return PARSE_LABEL[status] || status
}

function notifyLabel(status: string): string {
  return NOTIFY_LABEL[status] || status
}

function formatSize(bytes: number): string {
  if (!bytes) return '-'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

function timeOf(value: string): string {
  return value ? value.slice(5, 16) : ''
}

onMounted(() => {
  void load(true)
  timer = window.setInterval(() => void load(false), 5000)
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="mon-panel wb-monitor-panel file-module">
    <section class="panel glass file-panel">
      <div class="panel-head">
        <div>
          <div class="panel-title">群文件自动解析</div>
          <div class="panel-sub">wecom group files · auto form</div>
        </div>
        <div class="file-actions">
          <button type="button" class="mini-btn" :disabled="scanning" @click="scan">
            {{ scanning ? '扫描中…' : '立即扫描' }}
          </button>
          <button type="button" class="mini-btn" :disabled="loading" @click="load(true)">刷新</button>
        </div>
      </div>

      <div v-if="stats" class="file-stats">
        <span>全部 <strong>{{ stats.total }}</strong></span>
        <span>解析中 <strong>{{ stats.parsing + stats.downloading + stats.pending }}</strong></span>
        <span>已解析 <strong>{{ stats.parsed }}</strong></span>
        <span>失败 <strong>{{ stats.error }}</strong></span>
        <span>已群内提示 <strong>{{ stats.notified }}</strong></span>
      </div>

      <div v-if="error" class="file-error" role="alert">{{ error }}</div>

      <div v-if="loading && !hasFiles" class="empty-state">正在读取群文件任务…</div>
      <div v-else-if="!hasFiles" class="empty-state">
        目标群里有人发文件后，这里会自动出现下载、解析和缺项提示进度。
      </div>

      <div v-else class="file-list">
        <article v-for="task in files" :key="task.id" class="file-card" :class="`state-${task.parseStatus}`">
          <div class="file-top">
            <div class="file-source">
              <span class="file-group">{{ task.groupName || '未知群聊' }}</span>
              <span class="file-dot">·</span>
              <span class="file-sender">{{ task.senderName || '未知成员' }}</span>
              <span class="file-time">{{ timeOf(task.createdAt) }}</span>
            </div>
            <div class="file-badges">
              <span class="file-badge parse">{{ statusLabel(task.parseStatus) }}</span>
              <span v-if="task.parseStatus === 'parsed'" class="file-badge notify" :class="`notify-${task.notifyStatus}`">
                {{ notifyLabel(task.notifyStatus) }}
              </span>
            </div>
          </div>

          <div class="file-name">{{ task.fileName }}</div>
          <div class="file-meta">
            <span>{{ formatSize(task.fileSize) }}</span>
            <span v-if="task.itemCount">识别 {{ task.itemCount }} 项</span>
            <span v-if="task.parseStage && task.parseStatus === 'parsing'">
              {{ task.parseStage }} · {{ task.parsePercent }}%
            </span>
            <span v-if="task.formTaskId">自动表单任务 {{ task.formTaskId }}</span>
          </div>

          <div v-if="task.parseStatus === 'parsing'" class="file-progress">
            <span :style="{ width: `${task.parsePercent}%` }"></span>
          </div>

          <div v-if="task.projectMissing && task.projectMissing.length" class="file-missing">
            <div class="missing-title">还缺少以下信息</div>
            <div class="missing-tags">
              <span v-for="item in task.projectMissing" :key="item" class="missing-tag">{{ item }}</span>
            </div>
          </div>

          <div v-if="task.parseError" class="file-failure">解析失败：{{ task.parseError }}</div>
          <div v-if="task.notifyStatus === 'error' && task.notifyError" class="file-failure">
            群提示失败：{{ task.notifyError }}
          </div>
          <div v-if="task.notifyStatus === 'skipped' && task.notifyError" class="file-failure">
            已跳过群提示：{{ task.notifyError }}
          </div>

          <div class="file-card-foot">
            <span class="file-updated">更新于 {{ task.updatedAt }}</span>
            <div class="file-card-actions">
              <button
                v-if="task.parseStatus === 'error' || (task.parseStatus === 'parsed' && task.itemCount === 0)"
                type="button"
                class="mini-btn"
                :disabled="busyId === task.id"
                @click="retry(task)"
              >重新解析</button>
              <button
                v-if="task.parseStatus === 'parsed' && task.projectMissing.length"
                type="button"
                class="mini-btn"
                :disabled="busyId === task.id"
                @click="notify(task)"
              >{{ task.notifyStatus === 'sent' ? '重新发送群提示' : '发送群提示' }}</button>
            </div>
          </div>
        </article>
      </div>

      <div class="panel-foot">
        <span>目标群：按群名自动匹配，不展示群 ID / 人员 ID</span>
        <span>{{ files.length }} FILES</span>
      </div>
    </section>
  </div>
</template>

<style scoped>
.file-module {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.file-panel {
  padding: 20px 22px;
}

.file-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.file-stats {
  display: flex;
  flex-wrap: wrap;
  gap: 10px 22px;
  margin: 4px 0 16px;
  color: rgba(var(--ink-rgb), 0.55);
  font-size: 11px;
}

.file-stats strong {
  color: rgba(var(--ink-rgb), 0.9);
  font-weight: 500;
}

.file-error {
  margin: 10px 0;
  padding: 10px 12px;
  border-radius: 10px;
  border: 1px solid rgba(var(--danger-rgb), 0.35);
  background: rgba(var(--danger-rgb), 0.08);
  color: rgba(var(--danger-rgb), 0.95);
  font-size: 11.5px;
}

.file-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.file-card {
  padding: 14px 16px;
  border-radius: 14px;
  border: 1px solid rgba(var(--ink-rgb), 0.1);
  background: rgba(var(--surface-rgb), 0.42);
}

.file-card.state-error {
  border-color: rgba(var(--danger-rgb), 0.28);
}

.file-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.file-source {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  font-size: 11.5px;
  color: rgba(var(--ink-rgb), 0.62);
}

.file-group {
  color: rgba(var(--ink-rgb), 0.92);
  font-weight: 600;
}

.file-sender {
  color: rgba(var(--ink-rgb), 0.82);
}

.file-dot {
  color: rgba(var(--ink-rgb), 0.28);
}

.file-time {
  margin-left: 6px;
  color: rgba(var(--ink-rgb), 0.35);
}

.file-badges {
  display: flex;
  align-items: center;
  gap: 6px;
}

.file-badge {
  display: inline-flex;
  align-items: center;
  padding: 3px 8px;
  border-radius: 999px;
  border: 1px solid rgba(var(--ink-rgb), 0.15);
  font-size: 10px;
  color: rgba(var(--ink-rgb), 0.62);
}

.file-badge.parse {
  border-color: rgba(var(--aqua-rgb), 0.35);
  background: rgba(var(--aqua-rgb), 0.1);
  color: rgba(var(--aqua-rgb), 0.95);
}

.file-card.state-error .file-badge.parse {
  border-color: rgba(var(--danger-rgb), 0.4);
  background: rgba(var(--danger-rgb), 0.12);
  color: rgba(var(--danger-rgb), 0.95);
}

.file-badge.notify-sent {
  border-color: rgba(var(--aqua-rgb), 0.3);
  color: rgba(var(--aqua-rgb), 0.9);
}

.file-badge.notify-error {
  border-color: rgba(var(--danger-rgb), 0.35);
  color: rgba(var(--danger-rgb), 0.9);
}

.file-name {
  margin-top: 9px;
  font-size: 15px;
  color: rgba(var(--ink-rgb), 0.94);
  word-break: break-all;
}

.file-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 14px;
  margin-top: 6px;
  color: rgba(var(--ink-rgb), 0.46);
  font-size: 10.5px;
}

.file-progress {
  height: 3px;
  margin-top: 10px;
  overflow: hidden;
  border-radius: 999px;
  background: rgba(var(--ink-rgb), 0.08);
}

.file-progress span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: rgba(var(--aqua-rgb), 0.75);
  transition: width 0.3s ease;
}

.file-missing {
  margin-top: 10px;
  padding: 9px 11px;
  border-radius: 10px;
  border: 1px solid rgba(var(--warm-rgb), 0.2);
  background: rgba(var(--warm-rgb), 0.06);
}

.missing-title {
  margin-bottom: 6px;
  color: rgba(var(--warm-rgb), 0.9);
  font-size: 10.5px;
}

.missing-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.missing-tag {
  padding: 2px 7px;
  border-radius: 6px;
  background: rgba(var(--warm-rgb), 0.12);
  color: rgba(var(--ink-rgb), 0.82);
  font-size: 10.5px;
  line-height: 1.5;
}

.file-failure {
  margin-top: 9px;
  color: rgba(var(--danger-rgb), 0.9);
  font-size: 10.5px;
  word-break: break-word;
}

.file-card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 10px;
}

.file-updated {
  color: rgba(var(--ink-rgb), 0.28);
  font-size: 9.5px;
}

.file-card-actions {
  display: flex;
  gap: 6px;
}

.file-card-actions .mini-btn {
  cursor: pointer;
}
</style>
