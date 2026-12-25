<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import WbIcon from '../WbIcon.vue'
import { listArchiveGeneratedForms } from '@/api/archive'
import type { ArchiveGeneratedForm } from '@/api/archive'
import { downloadGeneratedCard } from '@/api/formFill'
import type { FormTaskSummary } from '@/api/formFillTypes'
import { saveBlobAs } from '@/utils/saveFile'

const props = defineProps<{
  tasks: FormTaskSummary[]
  activeId: string
  search: string
  statusFilter: string
  loadingTasks: boolean
  renamingId: string
  renameValue: string
  confirmingId: string
  localLabel: string
}>()

const emit = defineEmits<{
  (e: 'edit', item: ArchiveGeneratedForm): void
  (e: 'select', task: FormTaskSummary): void
  (e: 'rename-start', task: FormTaskSummary): void
  (e: 'rename-commit'): void
  (e: 'rename-cancel'): void
  (e: 'update:renameValue', value: string): void
  (e: 'delete-start', task: FormTaskSummary): void
  (e: 'delete-confirm', id: string): void
  (e: 'delete-cancel'): void
}>()

type PanelRow =
  | { key: string; kind: 'form'; task: FormTaskSummary | null; form: ArchiveGeneratedForm }
  | { key: string; kind: 'task'; task: FormTaskSummary }

const forms = ref<ArchiveGeneratedForm[]>([])
const loading = ref(true)
const error = ref('')
const notice = ref('')
const busyId = ref('')
const refreshing = ref(false)
const refreshedAt = ref('')
let timer: number | undefined
let inflight: Promise<void> | null = null

function nowText(): string {
  return new Date().toLocaleTimeString('zh-CN', { hour12: false })
}

function formatTime(value?: string): string {
  if (!value) return ''
  return value.length >= 16 ? `${value.slice(5, 10)} ${value.slice(11, 16)}` : value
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

function matchesKeyword(text: string, keyword: string): boolean {
  return !keyword || text.toLowerCase().includes(keyword)
}

const rows = computed<PanelRow[]>(() => {
  const keyword = props.search.trim().toLowerCase()
  const formsByTask = new Map<string, ArchiveGeneratedForm[]>()
  for (const form of forms.value) {
    if (!form.formTaskId) continue
    const list = formsByTask.get(form.formTaskId) || []
    list.push(form)
    formsByTask.set(form.formTaskId, list)
  }

  const visible: PanelRow[] = []
  const used = new Set<string>()

  for (const task of props.tasks) {
    if (props.statusFilter && task.status !== props.statusFilter) continue
    const taskForms = formsByTask.get(task.id) || []
    const taskHit = matchesKeyword(`${task.name} ${task.unit_kw || ''}`, keyword)
    const matchedForms = taskForms.filter((form) =>
      taskHit || matchesKeyword(`${form.name} ${form.sourceLabel} ${form.sourceFileName} ${form.groupName} ${form.templateName}`, keyword),
    )
    if (!taskHit && !matchedForms.length) continue
    if (task.status === 'generated' && matchedForms.length) {
      for (const form of matchedForms) {
        visible.push({ key: `form-${form.taskId}-${form.id}`, kind: 'form', task, form })
        used.add(`${form.taskId}-${form.id}`)
      }
      continue
    }
    if (taskHit) visible.push({ key: `task-${task.id}`, kind: 'task', task })
  }

  if (!props.statusFilter || props.statusFilter === 'generated') {
    for (const form of forms.value) {
      const id = `${form.taskId}-${form.id}`
      if (used.has(id)) continue
      const linked = form.formTaskId ? props.tasks.find((task) => task.id === form.formTaskId) : undefined
      if (linked?.status === 'generated') continue
      if (props.statusFilter === 'generated' && linked) continue
      if (!matchesKeyword(`${form.name} ${form.sourceLabel} ${form.sourceFileName} ${form.groupName} ${form.templateName}`, keyword)) continue
      visible.push({ key: `form-${id}`, kind: 'form', task: linked || null, form })
    }
  }

  return visible
})

async function fetchForms(): Promise<void> {
  const data = await listArchiveGeneratedForms(100)
  forms.value = data.forms || []
  error.value = ''
  refreshedAt.value = nowText()
}

async function load(manual = false): Promise<void> {
  if (manual && refreshing.value) return
  if (inflight) {
    if (!manual) return
    await inflight
  }
  if (manual) refreshing.value = true
  const request = fetchForms()
  inflight = request
  try {
    await request
    if (manual) notice.value = `已刷新 ${refreshedAt.value}`
  } catch (e) {
    error.value = (e as Error).message || '表单列表读取失败'
  } finally {
    inflight = null
    loading.value = false
    if (manual) refreshing.value = false
  }
}

async function downloadForm(item: ArchiveGeneratedForm): Promise<void> {
  if (busyId.value) return
  busyId.value = item.id
  notice.value = ''
  try {
    const filename = item.name || '资产信息卡.xlsx'
    const result = await saveBlobAs(
      downloadGeneratedCard(item.id).then((file) => file.blob),
      filename,
      'Excel 信息卡',
      'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      '.xlsx',
    )
    if (result === 'saved') notice.value = `已保存：${filename}`
    else if (result === 'cancelled') notice.value = '已取消保存'
    else notice.value = `已开始下载：${filename}`
  } catch (e) {
    notice.value = (e as Error).message || '下载失败'
  } finally {
    busyId.value = ''
  }
}

function editForm(item: ArchiveGeneratedForm): void {
  notice.value = ''
  if (!item.formTaskId) {
    notice.value = '这条生成记录没有关联可修改的解析任务'
    return
  }
  emit('edit', item)
}

function selectRow(row: PanelRow): void {
  if (props.renamingId || props.confirmingId) return
  if (row.task) emit('select', row.task)
  else if (row.form.formTaskId) editForm(row.form)
}

function rowTask(row: PanelRow): FormTaskSummary | null {
  return row.task
}

function rowActive(row: PanelRow): boolean {
  if (row.task) return row.task.id === props.activeId
  return Boolean(row.form.formTaskId && row.form.formTaskId === props.activeId)
}

onMounted(() => {
  void load()
  timer = window.setInterval(() => { void load() }, 5000)
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
})

defineExpose({ refresh: () => load(true) })
</script>

<template>
  <aside class="panel glass form-generated-panel" aria-label="对话任务">
    <slot />

    <div v-if="error" class="fgp-error" role="alert">{{ error }}</div>

    <div class="fgp-list" :class="{ loading: loading || loadingTasks }">
      <div v-if="loading && !rows.length" class="empty-state">正在读取对话与表单…</div>
      <template v-else>
        <article
          v-for="row in rows"
          :key="row.key"
          class="fgp-card"
          :class="{ active: rowActive(row) }"
          role="button"
          tabindex="0"
          @click="selectRow(row)"
          @keydown.enter.prevent="selectRow(row)"
        >
          <div class="fgp-source">
            <span>{{ row.kind === 'form' ? row.form.sourceLabel : row.task.name }}</span>
            <span
              v-if="row.kind === 'form'"
              class="fti-status ok"
            ><i></i>已生成</span>
            <span
              v-else
              class="fti-status"
              :class="statusClass(row.task.status)"
            ><i></i>{{ statusLabel(row.task.status) }}</span>
          </div>
          <div class="fgp-row">
            <div class="fgp-icon"><WbIcon name="file" :size="14" /></div>
            <div class="fgp-main">
              <div class="fgp-name" :title="row.kind === 'form' ? row.form.name : (row.task.generated_name || taskMeta(row.task))">
                {{ row.kind === 'form' ? row.form.name : (row.task.generated_name || taskMeta(row.task)) }}
              </div>
              <div class="fgp-meta">
                <template v-if="row.kind === 'form'">
                  {{ row.form.templateName || '信息卡' }} · {{ row.form.rows }} 行
                  <template v-if="row.form.generatedAt"> · {{ row.form.generatedAt }}</template>
                </template>
                <template v-else>
                  {{ formatTime(row.task.updated) }}
                  <template v-if="row.task.generated_name"> · {{ taskMeta(row.task) }}</template>
                </template>
              </div>
            </div>
          </div>
          <div v-if="row.kind === 'form'" class="fgp-actions">
            <button type="button" class="tool-btn fgp-download" :disabled="busyId === row.form.id" @click.stop="downloadForm(row.form)">
              <WbIcon name="download" :size="10" />
              {{ busyId === row.form.id ? '准备中…' : '下载表单' }}
            </button>
            <button
              type="button"
              class="tool-btn fgp-edit"
              :disabled="!row.form.formTaskId"
              :title="row.form.formTaskId ? '载入历史解析信息，修改后请手动点击「生成信息卡」' : '这条生成记录没有关联的解析任务'"
              @click.stop="editForm(row.form)"
            >
              <WbIcon name="pen" :size="10" />
              去修改
            </button>
          </div>

          <div v-if="rowTask(row)" class="fti-actions">
            <button type="button" class="fti-action" title="重命名" @click.stop="emit('rename-start', rowTask(row)!)">
              <WbIcon name="pen" :size="10" />
            </button>
            <button type="button" class="fti-action" title="删除对话" @click.stop="emit('delete-start', rowTask(row)!)">
              <WbIcon name="trash" :size="10" />
            </button>
          </div>

          <div v-if="row.task && renamingId === row.task.id" class="fti-rename" @click.stop>
            <input
              :value="renameValue"
              type="text"
              aria-label="对话名称"
              @input="emit('update:renameValue', ($event.target as HTMLInputElement).value)"
              @keydown.enter.prevent="emit('rename-commit')"
              @keydown.esc="emit('rename-cancel')"
            />
            <button type="button" @click="emit('rename-commit')">确定</button>
            <button type="button" class="muted" @click="emit('rename-cancel')">取消</button>
          </div>

          <div v-if="row.task && confirmingId === row.task.id" class="fti-confirm" @click.stop>
            <span>删除这个对话？</span>
            <button type="button" class="danger" @click="emit('delete-confirm', row.task.id)">删除</button>
            <button type="button" class="muted" @click="emit('delete-cancel')">取消</button>
          </div>
        </article>
        <div v-if="!rows.length && !error" class="empty-state">
          <span class="empty-dot" aria-hidden="true"></span>
          <span>还没有匹配的对话。拖入资料或新建一个对话开始。</span>
        </div>
      </template>
    </div>

    <div class="fgp-foot">
      <span>{{ rows.length }} 条</span>
      <span>{{ localLabel }} · 更新于 {{ refreshedAt || '—' }}</span>
    </div>
    <div v-if="notice" class="fgp-notice" role="status">{{ notice }}</div>
  </aside>
</template>

<style scoped>
.form-generated-panel {
  width: 332px;
  flex: 0 0 332px;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 9px;
  padding: 15px 15px 13px;
  border-radius: 22px;
  overflow: hidden;
}

.fgp-list {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 9px;
  padding-top: 3px;
}

.fgp-list.loading { opacity: 0.55; }

.fgp-card {
  position: relative;
  padding: 10px 10px 9px;
  border-radius: 13px;
  border: 1px solid rgba(var(--warm-rgb), 0.22);
  background: rgba(var(--warm-rgb), 0.055);
  cursor: pointer;
}

.fgp-card.active {
  border-color: rgba(var(--warm-rgb), 0.48);
  background: rgba(var(--warm-rgb), 0.1);
}

.fgp-source {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  padding-right: 36px;
  color: rgba(var(--warm-rgb), 0.86);
  font-size: max(calc(8.5px * var(--fs, 1)), var(--fs-floor, 8.5px));
  line-height: 1.45;
  font-weight: 600;
}

.fgp-row { display: flex; align-items: flex-start; gap: 8px; margin-top: 7px; }

.fgp-icon {
  width: 24px;
  height: 24px;
  flex: 0 0 24px;
  display: grid;
  place-items: center;
  border-radius: 8px;
  background: rgba(var(--ink-rgb), 0.06);
  color: rgba(var(--ink-rgb), 0.62);
}

.fgp-main { min-width: 0; flex: 1; }
.fgp-name { color: rgba(var(--ink-rgb), 0.9); line-height: 1.45; word-break: break-all; font-size: max(calc(9.5px * var(--fs, 1)), var(--fs-floor, 9.5px)); }
.fgp-meta { margin-top: 3px; color: rgba(var(--ink-rgb), 0.4); line-height: 1.45; font-size: max(calc(7.5px * var(--fs, 1)), var(--fs-floor, 7.5px)); }

.fgp-actions { display: flex; gap: 8px; margin-top: 8px; }
.fgp-actions .tool-btn { flex: 1 1 0; min-width: 0; justify-content: center; }
.fgp-download { width: auto; margin-top: 0; }
.fgp-edit {
  border-color: rgba(var(--warm-rgb), 0.24);
  background: rgba(var(--warm-rgb), 0.08);
  color: rgba(var(--warm-rgb), 0.86);
}
.fgp-edit:disabled { opacity: 0.45; cursor: not-allowed; }
.fgp-foot {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  color: rgba(var(--ink-rgb), 0.35);
  line-height: 1.45;
  font-size: max(calc(7.5px * var(--fs, 1)), var(--fs-floor, 7.5px));
}
.fgp-error { padding: 7px 9px; border-radius: 9px; color: rgba(var(--danger-rgb), 0.9); background: rgba(var(--danger-rgb), 0.06); font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px)); }
.fgp-notice { padding: 7px 9px; border-radius: 9px; color: rgba(var(--warm-rgb), 0.86); background: rgba(var(--warm-rgb), 0.08); font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px)); word-break: break-all; }

.fgp-card .fti-actions { top: 8px; }

@media (max-width: 1430px) {
  .form-generated-panel { width: 308px; flex-basis: 308px; }
}

@media (max-width: 1220px) {
  .form-generated-panel {
    order: 3;
    width: 100%;
    flex-basis: 100%;
    min-height: 320px;
    max-height: 520px;
  }
}
</style>
