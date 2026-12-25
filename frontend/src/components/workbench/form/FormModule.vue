<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import '@/assets/form.css'
import { ElNotification } from 'element-plus'
import {
  dismissHeldArchiveFile,
  listArchiveGenerationExceptions,
  listHeldArchiveFiles,
  processHeldArchiveFile,
  resolveArchiveGenerationException,
} from '@/api/archive'
import type { ArchiveFileTaskView, ArchiveGenerationException } from '@/api/archive'
import { FORM_FILL_BASE, FORM_FILL_MODE, getBackendHealth } from '@/api/formFill'
import type { FormBackendHealth } from '@/api/formFill'
import type { FormTab } from '@/api/formFillTypes'
import FormExceptions from './FormExceptions.vue'
import FormUnprocessed from './FormUnprocessed.vue'
import FormWorkbench from './FormWorkbench.vue'
import FormSettings from './FormSettings.vue'

const props = withDefaults(defineProps<{ initialTab?: string }>(), { initialTab: 'workbench' })

const TABS: Array<{ key: FormTab; label: string }> = [
  { key: 'workbench', label: '生成工作台' },
  { key: 'resources', label: '模板 / 模型' },
  { key: 'manual', label: '人工处理' },
]

function validTab(value: string): FormTab {
  if (value === 'resources') return 'resources'
  if (value === 'manual' || value === 'exceptions' || value === 'unprocessed') return 'manual'
  return 'workbench'
}

const tab = ref<FormTab>(validTab(props.initialTab))
const workbenchRef = ref<InstanceType<typeof FormWorkbench> | null>(null)
const health = ref<FormBackendHealth | null>(null)
const exceptions = ref<ArchiveGenerationException[]>([])
const exceptionsLoading = ref(true)
const exceptionsError = ref('')
const exceptionsRefreshing = ref(false)
const exceptionsRefreshedAt = ref('')
const heldFiles = ref<ArchiveFileTaskView[]>([])
const heldLoading = ref(true)
const heldError = ref('')
const heldRefreshing = ref(false)
const heldRefreshedAt = ref('')
const heldBusyId = ref<number | null>(null)
const exceptionBusyId = ref('')
let exceptionTimer: number | undefined
let exceptionsInflight: Promise<void> | null = null
let heldTimer: number | undefined
let heldInflight: Promise<void> | null = null

const healthText = computed(() => {
  if (FORM_FILL_MODE === 'mock') return '演示数据'
  if (!health.value) return '检测后端中…'
  if (!health.value.ok) return '后端未连接'
  const available = health.value.templates_available ?? 0
  const total = health.value.templates_total ?? 0
  return total ? `后端已连接 · 模板 ${available}/${total}` : '后端已连接'
})

const manualCount = computed(() => exceptions.value.length + heldFiles.value.length)

const healthClass = computed(() => {
  if (FORM_FILL_MODE === 'mock') return 'warn'
  if (!health.value) return 'muted'
  return health.value.ok ? 'ok' : 'err'
})

function applySearch(keyword: string): void {
  if (keyword) tab.value = 'workbench'
  void nextTick(() => workbenchRef.value?.applySearch(keyword))
}

function nowText(): string {
  return new Date().toLocaleTimeString('zh-CN', { hour12: false })
}

async function fetchExceptions(): Promise<void> {
  const data = await listArchiveGenerationExceptions(50)
  exceptions.value = data.exceptions || []
  exceptionsError.value = ''
  exceptionsRefreshedAt.value = nowText()
}

async function loadExceptions(manual = false): Promise<void> {
  if (manual && exceptionsRefreshing.value) return
  if (exceptionsInflight) {
    if (!manual) return
    await exceptionsInflight
  }
  if (manual) exceptionsRefreshing.value = true
  const request = fetchExceptions()
  exceptionsInflight = request
  try {
    await request
  } catch (error) {
    exceptionsError.value = (error as Error).message || '生成异常读取失败'
  } finally {
    exceptionsInflight = null
    exceptionsLoading.value = false
    if (manual) exceptionsRefreshing.value = false
  }
}

function refreshExceptions(): void {
  void loadExceptions(true)
}

async function fetchHeldFiles(): Promise<void> {
  const data = await listHeldArchiveFiles(100)
  heldFiles.value = data.files || []
  heldError.value = ''
  heldRefreshedAt.value = nowText()
}

async function loadHeldFiles(manual = false): Promise<void> {
  if (manual && heldRefreshing.value) return
  if (heldInflight) {
    if (!manual) return
    await heldInflight
  }
  if (manual) heldRefreshing.value = true
  const request = fetchHeldFiles()
  heldInflight = request
  try {
    await request
  } catch (error) {
    heldError.value = (error as Error).message || '未处理文件读取失败'
  } finally {
    heldInflight = null
    heldLoading.value = false
    if (manual) heldRefreshing.value = false
  }
}

function refreshHeldFiles(): void {
  void loadHeldFiles(true)
}

async function processHeldFile(task: ArchiveFileTaskView): Promise<void> {
  heldBusyId.value = task.id
  try {
    await processHeldArchiveFile(task.id)
    await loadHeldFiles(false)
    if (heldFiles.value.some((item) => item.id === task.id && item.parseStatus === 'out_of_scope')) {
      ElNotification({
        title: '不在解析范围',
        message: `《${task.fileName}》不属于入固类，不会解析也不会回群，请自行处理`,
        type: 'info',
      })
      return
    }
    ElNotification({
      title: '已开始处理',
      message: `《${task.fileName}》正在下载解析，完成后会按缺项结果回群`,
      type: 'success',
    })
  } catch {
    ElNotification({ title: '处理失败', message: '请检查后端或自动表单服务状态', type: 'warning' })
  } finally {
    heldBusyId.value = null
  }
}

async function removeHeldFile(task: ArchiveFileTaskView): Promise<void> {
  if (!window.confirm(`确认删除这条未处理提示？\n${task.fileName || '未命名文件'}\n删除后不会再处理这个文件。`)) return
  heldBusyId.value = task.id
  try {
    await dismissHeldArchiveFile(task.id)
    await loadHeldFiles(false)
  } catch (error) {
    ElNotification({
      title: '删除失败',
      message: (error as Error).message || '请检查后端状态',
      type: 'warning',
    })
  } finally {
    heldBusyId.value = null
  }
}

async function removeException(item: ArchiveGenerationException): Promise<void> {
  const title = item.fileName || item.taskName || item.formTaskId
  if (!window.confirm(`确认删除这条生成异常提示？\n${title}`)) return
  exceptionBusyId.value = item.formTaskId
  try {
    await resolveArchiveGenerationException(item.formTaskId)
    await loadExceptions(false)
  } catch (error) {
    ElNotification({
      title: '删除失败',
      message: (error as Error).message || '请检查后端状态',
      type: 'warning',
    })
  } finally {
    exceptionBusyId.value = ''
  }
}

function selectTab(key: FormTab): void {
  tab.value = key
  if (key === 'manual') {
    void loadExceptions()
    void loadHeldFiles()
  }
}

async function openExceptionTask(formTaskId: string): Promise<void> {
  tab.value = 'workbench'
  await nextTick()
  await workbenchRef.value?.openTaskById(formTaskId)
}

defineExpose({ applySearch, health, healthText, healthClass })

onMounted(async () => {
  void loadExceptions()
  void loadHeldFiles()
  exceptionTimer = window.setInterval(() => { void loadExceptions() }, 5000)
  heldTimer = window.setInterval(() => { void loadHeldFiles() }, 5000)
  health.value = await getBackendHealth()
})

onBeforeUnmount(() => {
  if (exceptionTimer) window.clearInterval(exceptionTimer)
  if (heldTimer) window.clearInterval(heldTimer)
})
</script>

<template>
  <section class="wb-form">
    <div class="mon-tabs glass form-tabs" role="tablist" aria-label="自动表单生成子导航">
      <button
        v-for="item in TABS"
        :key="item.key"
        type="button"
        class="mon-tab"
        :class="{ active: tab === item.key }"
        role="tab"
        :aria-selected="tab === item.key"
        @click="selectTab(item.key)"
      >
        {{ item.label }}
        <span v-if="item.key === 'resources'" class="tab-count">17</span>
        <span v-if="item.key === 'manual' && manualCount" class="tab-count exception-count">
          {{ manualCount }}
        </span>
      </button>
    </div>

    <div class="form-view">
      <FormWorkbench
        ref="workbenchRef"
        v-show="tab === 'workbench'"
      />
      <FormSettings v-show="tab === 'resources'" />
      <div v-show="tab === 'manual'" class="form-manual" aria-label="人工处理">
        <FormExceptions
          :items="exceptions"
          :loading="exceptionsLoading"
          :error="exceptionsError"
          :refreshing="exceptionsRefreshing"
          :refreshed-at="exceptionsRefreshedAt"
          :busy-id="exceptionBusyId"
          @open-task="openExceptionTask"
          @remove="removeException"
          @refresh="refreshExceptions"
        />
        <FormUnprocessed
          :items="heldFiles"
          :loading="heldLoading"
          :error="heldError"
          :refreshing="heldRefreshing"
          :refreshed-at="heldRefreshedAt"
          :busy-id="heldBusyId"
          @process="processHeldFile"
          @remove="removeHeldFile"
          @refresh="refreshHeldFiles"
        />
      </div>
    </div>

    <div class="mon-foot">
      <span v-if="FORM_FILL_MODE === 'mock'">
        演示数据 · 未连接后端（{{ FORM_FILL_BASE }}），移除 VITE_FORM_FILL_MODE=mock 或设为 live 即可接入 FastAPI 服务。
      </span>
      <span v-else>数据来自 backend-python 自动回填服务（FastAPI） · 接口模式 live · {{ FORM_FILL_BASE }}</span>
      <span>CORE 01 / FORM FILL</span>
    </div>
  </section>
</template>

<style scoped>
.wb-form {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.form-tabs {
  flex: 0 0 44px;
  min-height: 44px;
  overflow-x: auto;
}

.exception-count {
  color: rgba(var(--danger-rgb), 0.95);
  border-color: rgba(var(--danger-rgb), 0.25);
  background: rgba(var(--danger-rgb), 0.08);
}

.form-view {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.form-manual {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 14px;
}

@media (max-width: 1100px) {
  .form-manual {
    grid-template-columns: 1fr;
    overflow-y: auto;
  }
}

.mon-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  min-height: 18px;
  color: rgba(var(--ink-rgb), 0.28);
  font-size: max(calc(7px * var(--fs, 1)), var(--fs-floor, 7px));
  letter-spacing: 0.09em;
  text-transform: uppercase;
}

.mon-foot span:first-child {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.mon-foot span:last-child {
  flex: 0 0 auto;
  color: rgba(var(--warm-rgb), 0.36);
}

.status-chip.ok {
  color: rgba(var(--aqua-rgb), 0.82);
}

.status-chip.warn {
  color: rgba(var(--warm-rgb), 0.82);
}

.status-chip.err {
  color: rgba(251, 113, 133, 0.88);
}

.status-chip.muted {
  color: rgba(var(--ink-rgb), 0.4);
}

.status-chip.muted i {
  background: rgba(var(--ink-rgb), 0.32);
  box-shadow: none;
}

.status-chip.ok i {
  background: #37b26c;
  box-shadow: 0 0 8px rgba(55, 178, 108, 0.55);
}

.status-chip.warn i {
  background: #d9a441;
  box-shadow: none;
}

.status-chip.err i {
  background: #d9534f;
  box-shadow: 0 0 8px rgba(217, 83, 79, 0.5);
}

@media (max-height: 900px) {
  .wb-form {
    gap: 8px;
  }

  .mon-foot {
    display: none;
  }
}
</style>
