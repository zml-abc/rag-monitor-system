<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import WbIcon from '../WbIcon.vue'
import { listArchiveGeneratedForms } from '@/api/archive'
import type { ArchiveGeneratedForm } from '@/api/archive'
import { downloadGeneratedCard } from '@/api/formFill'
import { saveBlobAs } from '@/utils/saveFile'

const emit = defineEmits<{ (e: 'edit', item: ArchiveGeneratedForm): void }>()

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
    error.value = (e as Error).message || '已生成表单读取失败'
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

onMounted(() => {
  void load()
  timer = window.setInterval(() => { void load() }, 5000)
})

onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <aside class="panel glass form-generated-panel" aria-label="已生成表单">
    <div class="panel-head">
      <div>
        <div class="panel-title">已生成表单</div>
        <div class="panel-sub">{{ forms.length }} files · group upload</div>
      </div>
      <button type="button" class="fgp-refresh" :disabled="refreshing" @click="load(true)">
        {{ refreshing ? '刷新中…' : '刷新' }}
      </button>
    </div>

    <div class="fgp-hint">群文件自动生成后存放在这里，可直接下载。</div>
    <div v-if="error" class="fgp-error" role="alert">{{ error }}</div>

    <div class="fgp-list">
      <div v-if="loading" class="empty-state">正在读取已生成表单…</div>
      <template v-else>
        <article v-for="item in forms" :key="`${item.taskId}-${item.id}`" class="fgp-card">
          <div class="fgp-source">{{ item.sourceLabel }}</div>
          <div class="fgp-row">
            <div class="fgp-icon"><WbIcon name="file" :size="14" /></div>
            <div class="fgp-main">
              <div class="fgp-name" :title="item.name">{{ item.name }}</div>
              <div class="fgp-meta">
                {{ item.templateName || '信息卡' }} · {{ item.rows }} 行
                <template v-if="item.generatedAt"> · {{ item.generatedAt }}</template>
              </div>
            </div>
          </div>
          <div class="fgp-actions">
            <button type="button" class="tool-btn fgp-download" :disabled="busyId === item.id" @click="downloadForm(item)">
              <WbIcon name="download" :size="10" />
              {{ busyId === item.id ? '准备中…' : '下载表单' }}
            </button>
            <button
              type="button"
              class="tool-btn fgp-edit"
              :disabled="!item.formTaskId"
              :title="item.formTaskId ? '载入历史解析信息，修改后请手动点击「生成信息卡」' : '这条生成记录没有关联的解析任务'"
              @click="editForm(item)"
            >
              <WbIcon name="pen" :size="10" />
              去修改
            </button>
          </div>
        </article>
        <div v-if="!forms.length && !error" class="empty-state">暂无群文件自动生成的表单。</div>
      </template>
    </div>

    <div class="fgp-foot">根据群内提供的文件自动生成 · 更新于 {{ refreshedAt || '—' }}</div>
    <div v-if="notice" class="fgp-notice" role="status">{{ notice }}</div>
  </aside>
</template>

<style scoped>
.form-generated-panel {
  width: 298px;
  flex: 0 0 298px;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 9px;
  padding: 15px 15px 13px;
  border-radius: 22px;
  overflow: hidden;
}

.fgp-refresh {
  flex: 0 0 auto;
  white-space: nowrap;
  border: 0;
  background: none;
  color: rgba(var(--ink-rgb), 0.52);
  font-family: var(--font-ui);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  cursor: pointer;
}

.fgp-refresh:disabled { opacity: 0.45; cursor: default; }
.fgp-hint { color: rgba(var(--ink-rgb), 0.42); line-height: 1.55; font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px)); }

.fgp-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 9px;
  padding-top: 3px;
}

.fgp-card {
  padding: 10px 10px 9px;
  border-radius: 13px;
  border: 1px solid rgba(var(--warm-rgb), 0.22);
  background: rgba(var(--warm-rgb), 0.055);
}

.fgp-source {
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
.fgp-foot { color: rgba(var(--ink-rgb), 0.35); line-height: 1.45; font-size: max(calc(7.5px * var(--fs, 1)), var(--fs-floor, 7.5px)); }
.fgp-error { padding: 7px 9px; border-radius: 9px; color: rgba(var(--danger-rgb), 0.9); background: rgba(var(--danger-rgb), 0.06); font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px)); }
.fgp-notice { padding: 7px 9px; border-radius: 9px; color: rgba(var(--warm-rgb), 0.86); background: rgba(var(--warm-rgb), 0.08); font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px)); word-break: break-all; }

@media (max-width: 1430px) {
  .form-generated-panel { width: 272px; flex-basis: 272px; }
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
