<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import {
  deleteKnowledge,
  downloadKnowledgeExport,
  getSettingsBundle,
  listKnowledge,
  saveKnowledge,
} from '@/api/aiReply'
import type { Confidence, KnowledgeItem, KnowledgeStatus, RuntimeSettings, SettingsStats } from '@/api/aiReplyTypes'

const props = withDefaults(defineProps<{ initialKeyword?: string }>(), { initialKeyword: '' })
const emit = defineEmits<{ 'open-capture': [question: string] }>()

const rows = ref<KnowledgeItem[]>([])
const categories = ref<Array<[string, number]>>([])
const total = ref(0)
const page = ref(0)
const pageSize = 8
const pages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))
const keyword = ref(props.initialKeyword)
const category = ref('')
const status = ref('')
const loading = ref(false)
const exporting = ref('')
const error = ref('')
const searchInput = ref<HTMLInputElement | null>(null)
const stats = ref<SettingsStats | null>(null)
const runtime = ref<RuntimeSettings | null>(null)

const modalOpen = ref(false)
const editingId = ref<number | null>(null)
const modalTitle = ref('新增知识条目')
const modalMsg = ref('')
const form = ref({
  question: '',
  aliasesText: '',
  answer: '',
  category: '',
  scope: '未明确',
  confidence: 'high' as Confidence,
  status: 'active' as KnowledgeStatus,
  sourceRef: '',
  reviewAfter: '',
  conflictNote: '',
})

function isStale(date: string): boolean {
  return Boolean(date && date <= new Date().toISOString().slice(0, 10))
}

async function load(targetPage = page.value): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const data = await listKnowledge({
      keyword: keyword.value,
      category: category.value,
      status: status.value,
      page: Math.max(0, targetPage),
      pageSize,
    })
    total.value = data.total
    categories.value = data.categories
    const nextPages = Math.max(1, Math.ceil(total.value / pageSize))
    page.value = Math.min(Math.max(0, targetPage), nextPages - 1)
    rows.value = data.items
    if (!rows.value.length && total.value > 0 && page.value > 0) {
      await load(page.value - 1)
    }
  } catch {
    error.value = '知识条目读取失败，请检查接口状态。'
  } finally {
    loading.value = false
  }
}

function search(): void {
  void load(0)
}

function applySearch(value: string): void {
  keyword.value = value
  void nextTick(() => searchInput.value?.focus())
  void load(0)
}

defineExpose({ applySearch })

function chooseCategory(value: string): void {
  category.value = value
  void load(0)
}

function resetForm(): void {
  editingId.value = null
  modalTitle.value = '新增知识条目'
  modalMsg.value = ''
  form.value = {
    question: '',
    aliasesText: '',
    answer: '',
    category: category.value || '',
    scope: '未明确',
    confidence: 'high',
    status: 'active',
    sourceRef: '',
    reviewAfter: '',
    conflictNote: '',
  }
}

function openCreate(): void {
  resetForm()
  modalOpen.value = true
}

function openEdit(row: KnowledgeItem): void {
  editingId.value = row.id
  modalTitle.value = `编辑知识条目 #${row.id}`
  modalMsg.value = ''
  form.value = {
    question: row.question,
    aliasesText: row.aliases.join('\n'),
    answer: row.answer,
    category: row.category,
    scope: row.scope || '未明确',
    confidence: row.confidence,
    status: row.status,
    sourceRef: row.sourceRef,
    reviewAfter: row.reviewAfter,
    conflictNote: row.conflictNote,
  }
  modalOpen.value = true
}

async function submit(): Promise<void> {
  if (!form.value.question.trim() || !form.value.answer.trim()) {
    modalMsg.value = '标准问题和标准回答不能为空。'
    return
  }
  const result = await saveKnowledge({
    id: editingId.value ?? undefined,
    question: form.value.question.trim(),
    aliases: form.value.aliasesText
      .split('\n')
      .map((line) => line.trim())
      .filter(Boolean),
    answer: form.value.answer.trim(),
    category: form.value.category.trim() || '通用',
    scope: form.value.scope || '未明确',
    confidence: form.value.confidence,
    status: form.value.status,
    sourceRef: form.value.sourceRef.trim(),
    reviewAfter: form.value.reviewAfter,
    conflictNote: form.value.conflictNote.trim(),
  })
  if (!result.ok) {
    modalMsg.value = result.message
    return
  }
  modalOpen.value = false
  await load(editingId.value ? page.value : 0)
}

async function remove(row: KnowledgeItem): Promise<void> {
  if (!window.confirm(`确认删除这条知识？\n${row.question}`)) return
  const result = await deleteKnowledge(row.id)
  if (!result.ok) {
    error.value = result.message
    return
  }
  await load(page.value)
}

async function exportData(format: 'csv' | 'json'): Promise<void> {
  exporting.value = format
  error.value = ''
  try {
    await downloadKnowledgeExport(format)
  } catch {
    error.value = '导出失败，请稍后重试。'
  } finally {
    exporting.value = ''
  }
}

function goPage(delta: number): void {
  void load(page.value + delta)
}

async function loadRuntime(): Promise<void> {
  try {
    const bundle = await getSettingsBundle()
    stats.value = bundle.stats
    runtime.value = bundle.settings
  } catch {
    stats.value = null
    runtime.value = null
  }
}

onMounted(() => {
  void load(0)
  void loadRuntime()
})
</script>

<template>
  <div class="mon-panel mon-panel-knowledge wb-monitor-panel">
    <div class="stats-strip glass knowledge-stats">
      <div><strong>{{ stats?.online ?? 0 }}</strong><span>已上线知识</span></div>
      <div><strong>{{ stats?.review ?? 0 }}</strong><span>待复核</span></div>
      <div><strong>{{ stats?.errors ?? 0 }}</strong><span>模型异常</span></div>
      <div><strong>{{ stats?.pending ?? 0 }}</strong><span>待回复工单</span></div>
      <div><strong>{{ stats?.matchRate ?? 0 }}%</strong><span>近 30 天命中率</span></div>
      <div><strong>{{ stats?.total ?? 0 }}</strong><span>近 30 天提问</span></div>
    </div>
    <div class="knowledge-runtime glass">
      <span class="knowledge-runtime-title">知识运行</span>
      <span>已上线 {{ stats?.online ?? 0 }} 条</span>
      <span>待复核 {{ stats?.review ?? 0 }} 条</span>
      <span>命中率 {{ stats?.matchRate ?? 0 }}%</span>
      <span>上次重建 {{ runtime?.lastRebuild || '—' }}</span>
      <span class="knowledge-runtime-state" :class="{ warn: Boolean(stats?.errors) }">{{ stats?.errors ? '需关注' : '正常' }}</span>
    </div>
    <section class="panel glass knowledge-panel">
      <div class="knowledge-toolbar">
        <div class="k-title">
          <div class="panel-title">知识条目</div>
          <div class="panel-sub">{{ total }} online · {{ rows.filter((row) => row.status === 'needs_review').length }} to review</div>
        </div>

        <label class="k-search">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round"><circle cx="10.8" cy="10.8" r="6.3" /><path d="m16 16 4.4 4.4" /></svg>
          <input
            ref="searchInput"
            v-model="keyword"
            placeholder="搜索问题或答案"
            @keydown.enter.prevent="search"
          />
        </label>

        <div class="k-categories">
          <button type="button" class="filter-pill" :class="{ active: !category }" @click="chooseCategory('')">全部</button>
          <button
            v-for="[name, count] in categories.slice(0, 4)"
            :key="name"
            type="button"
            class="filter-pill"
            :class="{ active: category === name }"
            @click="chooseCategory(name)"
          >
            {{ name }} {{ count }}
          </button>
        </div>

        <select v-model="status" class="k-status-select" aria-label="知识状态" @change="load(0)">
          <option value="">全部状态</option>
          <option value="active">上线</option>
          <option value="needs_review">待复核</option>
        </select>

        <div class="k-actions">
          <button type="button" class="tool-btn" :disabled="Boolean(exporting)" @click="exportData('csv')">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3.5v11" /><path d="m7.5 10 4.5 4.5 4.5-4.5" /><path d="M4.5 18.5h15" /></svg>
            <span>{{ exporting === 'csv' ? '导出中…' : '一键导出（Excel）' }}</span>
          </button>
          <button type="button" class="tool-btn" :disabled="Boolean(exporting)" @click="exportData('json')">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round"><path d="M5 4.5h14v15H5z" /><path d="M9 8h6M9 12h6M9 16h3" /></svg>
            <span>{{ exporting === 'json' ? '备份中…' : 'JSON 备份' }}</span>
          </button>
          <button type="button" class="primary-btn small" @click="openCreate">＋ 新增知识</button>
        </div>
      </div>

      <div v-if="error" class="k-error" role="alert">{{ error }}</div>

      <div class="k-table">
        <div class="k-head">
          <span>状态</span>
          <span>问题</span>
          <span>回答</span>
          <span>分类</span>
          <span>置信度</span>
          <span>复核</span>
          <span>操作</span>
        </div>
        <div v-if="loading" class="empty-state">正在读取知识条目…</div>
        <template v-else>
          <div v-for="row in rows" :key="row.id" class="k-row">
            <span class="k-status" :class="{ review: row.status === 'needs_review' }">
              <i></i>{{ row.status === 'active' ? '上线' : '待复核' }}
            </span>
            <span class="k-q" :title="row.question">
              {{ row.question }}
              <span v-if="row.aliases.length" class="k-alias">{{ row.aliases.slice(0, 2).join(' / ') }}</span>
            </span>
            <span class="k-a" :title="row.answer">{{ row.answer }}</span>
            <span class="k-cat">{{ row.category || '通用' }}</span>
            <span class="k-conf" :class="row.confidence">{{ row.confidence }}</span>
            <span class="k-date" :style="isStale(row.reviewAfter) ? 'color:rgba(var(--warm-rgb),.78)' : ''">{{ row.reviewAfter || '—' }}</span>
            <span class="row-actions">
              <button type="button" @click="openEdit(row)">编辑</button>
              <em>·</em>
              <button type="button" class="danger" @click="remove(row)">删除</button>
            </span>
          </div>
          <div v-if="!rows.length" class="empty-state">
            没有符合条件的知识条目。可以
            <button type="button" class="inline-link" @click="emit('open-capture', keyword)">补充一条</button>
            。
          </div>
        </template>
      </div>

      <div class="panel-foot">
        <span>共 {{ total }} 条 · 第 {{ page + 1 }} / {{ pages }} 页</span>
        <span class="pager">
          <button type="button" class="link bare-link" :disabled="page <= 0" @click="goPage(-1)">上一页</button>
          <span class="mono">{{ page + 1 }} / {{ pages }}</span>
          <button type="button" class="link bare-link" :disabled="page >= pages - 1" @click="goPage(1)">下一页</button>
        </span>
      </div>
    </section>

    <div v-if="modalOpen" class="modal-mask on" @click.self="modalOpen = false">
      <div class="modal-card" role="dialog" aria-modal="true" :aria-label="modalTitle">
        <div class="modal-head">
          <div>
            <h3>{{ modalTitle }}</h3>
            <p>QUESTION ENTRY</p>
          </div>
          <button type="button" class="modal-close" aria-label="关闭" @click="modalOpen = false">×</button>
        </div>
        <div class="modal-grid">
          <div class="modal-field full">
            <label>标准问题</label>
            <input v-model="form.question" placeholder="客户最常问的那句话" />
          </div>
          <div class="modal-field full">
            <label>相似问法（每行一个）</label>
            <textarea v-model="form.aliasesText" placeholder="同一件事的其它说法"></textarea>
          </div>
          <div class="modal-field full">
            <label>标准回答</label>
            <textarea v-model="form.answer" placeholder="可直接对外发送的答复"></textarea>
          </div>
          <div class="modal-field">
            <label>分类</label>
            <input v-model="form.category" placeholder="入库 / 入固标准 / 折旧" />
          </div>
          <div class="modal-field">
            <label>适用范围</label>
            <input v-model="form.scope" placeholder="未明确" />
          </div>
          <div class="modal-field">
            <label>置信度</label>
            <select v-model="form.confidence">
              <option value="high">high</option>
              <option value="medium">medium</option>
              <option value="low">low</option>
            </select>
          </div>
          <div class="modal-field">
            <label>状态</label>
            <select v-model="form.status">
              <option value="active">上线</option>
              <option value="needs_review">待复核</option>
            </select>
          </div>
          <div class="modal-field">
            <label>依据 / 出处</label>
            <input v-model="form.sourceRef" placeholder="谁、何时、在哪答复" />
          </div>
          <div class="modal-field">
            <label>下次复核日期</label>
            <input v-model="form.reviewAfter" type="date" />
          </div>
          <div class="modal-field full">
            <label>冲突 / 备注</label>
            <input v-model="form.conflictNote" placeholder="可选" />
          </div>
        </div>
        <div class="modal-actions">
          <span class="modal-msg bad">{{ modalMsg }}</span>
          <button type="button" class="ghost-btn" @click="modalOpen = false">取消</button>
          <button type="button" class="primary-btn" @click="submit">保存</button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.mon-panel.wb-monitor-panel {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.knowledge-panel {
  overflow: hidden;
}

.k-error {
  padding: 7px 10px;
  border-radius: 8px;
  border: 1px solid rgba(251, 113, 133, 0.18);
  background: rgba(251, 113, 133, 0.05);
  color: rgba(251, 179, 190, 0.78);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.knowledge-stats {
  flex: 0 0 auto;
  min-height: 52px;
  padding: 8px 12px;
}

.knowledge-stats strong {
  font-size: max(calc(16px * var(--fs, 1)), var(--fs-floor, 16px));
}

.knowledge-runtime {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 14px;
  min-height: 32px;
  padding: 6px 12px;
  border-radius: 12px;
  color: rgba(var(--ink-rgb), 0.52);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.knowledge-runtime-title {
  color: rgba(var(--ink-rgb), 0.78);
  font-weight: 600;
}

.knowledge-runtime-state {
  margin-left: auto;
  color: rgba(var(--aqua-rgb), 0.82);
}

.knowledge-runtime-state.warn {
  color: rgba(var(--warm-rgb), 0.86);
}

.k-search {
  flex: 0 1 240px;
}

.knowledge-toolbar {
  flex-wrap: wrap;
}

.k-actions {
  flex: 0 0 auto;
}

.k-actions .primary-btn {
  flex: 0 0 auto;
  height: 36px;
  padding: 0 14px;
  white-space: nowrap;
}

.k-actions .tool-btn {
  height: 36px;
  padding: 0 14px;
  border: 1px solid rgba(var(--ink-rgb), 0.14);
  border-radius: 9px;
  background: rgba(var(--ink-rgb), 0.05);
  color: rgba(var(--ink-rgb), 0.78);
  font-size: max(calc(12px * var(--fs, 1)), var(--fs-floor, 12px));
}

.k-actions .tool-btn svg {
  width: 15px;
  height: 15px;
  opacity: 0.72;
}

.k-categories {
  flex: 0 1 auto;
  max-width: 390px;
}

.filter-pill,
.k-actions button,
.row-actions button,
.bare-link,
.inline-link {
  font-family: var(--font-ui);
  cursor: pointer;
}

.filter-pill {
  border: 1px solid rgba(var(--ink-rgb), 0.09);
  background: none;
}

.filter-pill.active {
  color: rgba(var(--warm-rgb), 0.8);
  border-color: rgba(var(--warm-rgb), 0.2);
  background: rgba(var(--warm-rgb), 0.08);
}

.k-alias {
  display: block;
  margin-top: 3px;
  overflow: hidden;
  color: rgba(var(--ink-rgb), 0.25);
  font-size: max(calc(7px * var(--fs, 1)), var(--fs-floor, 7px));
  text-overflow: ellipsis;
  white-space: nowrap;
}

.k-status.review {
  color: rgba(var(--warm-rgb), 0.7);
}

.k-status.review i {
  background: rgba(var(--warm-rgb), 0.7);
}

.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  font-size: max(calc(7px * var(--fs, 1)), var(--fs-floor, 7px));
  color: rgba(var(--ink-rgb), 0.3);
  white-space: nowrap;
}

.row-actions button {
  padding: 0;
  border: 0;
  background: none;
  color: rgba(var(--ink-rgb), 0.5);
  font-size: max(calc(7px * var(--fs, 1)), var(--fs-floor, 7px));
}

.row-actions button:hover {
  color: rgba(var(--warm-rgb), 0.8);
}

.row-actions button.danger:hover {
  color: rgba(251, 113, 133, 0.9);
}

.row-actions em {
  color: rgba(var(--ink-rgb), 0.18);
  font-style: normal;
}

.bare-link {
  padding: 0;
  border: 0;
  background: none;
}

.link.bare-link {
  color: rgba(var(--ink-rgb), 0.56);
}

.link.bare-link:disabled {
  opacity: 0.35;
  cursor: not-allowed;
}

.pager {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}

.mono {
  font-family: var(--font-mono);
}

.inline-link {
  padding: 0;
  border: 0;
  background: none;
  color: rgba(var(--warm-rgb), 0.7);
  font-size: inherit;
  text-decoration: underline;
  text-underline-offset: 3px;
}

@media (max-width: 1120px) {
  .knowledge-toolbar {
    flex-wrap: wrap;
  }

  .k-search {
    flex: 1 1 100%;
  }

  .k-categories {
    max-width: none;
  }
}
</style>
