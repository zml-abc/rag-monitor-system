<script setup lang="ts">
import type { ArchiveGenerationException } from '@/api/archive'

defineProps<{
  items: ArchiveGenerationException[]
  loading: boolean
  error: string
  refreshing: boolean
  refreshedAt: string
  busyId: string
}>()

const emit = defineEmits<{
  openTask: [formTaskId: string]
  remove: [item: ArchiveGenerationException]
  refresh: []
}>()
</script>

<template>
  <section class="panel glass form-exceptions" aria-label="生成异常">
    <div class="fx-head">
      <div>
        <div class="panel-title">生成异常</div>
        <div class="panel-sub">{{ items.length }} exceptions · need manual fix</div>
      </div>
      <button type="button" class="tool-btn fx-refresh" :disabled="refreshing" @click="emit('refresh')">
        {{ refreshing ? '刷新中…' : '刷新' }}
      </button>
    </div>

    <div class="fx-hint">
      生成失败、文件识别失败、压缩包超出数量或大小上限、压缩包里还有压缩包，以及模板、资产分类需要人工修正的任务会显示在这里。
      <span class="fx-updated">最近刷新：{{ refreshedAt || '—' }}</span>
    </div>
    <div v-if="error" class="fx-error" role="alert">{{ error }}</div>

    <div v-if="loading" class="empty-state">正在读取生成异常…</div>
    <div v-else-if="!items.length" class="empty-state">暂无生成异常，当前没有需要人工修正的生成任务。</div>
    <div v-else class="fx-list">
      <article v-for="item in items" :key="item.formTaskId" class="fx-card">
        <div class="fx-card-head">
          <div class="fx-source">{{ item.sourceLabel || '自动表单生成' }}</div>
          <span class="fx-tag">{{ item.formTaskId.startsWith('archive-file-') ? '无法解析' : '待人工修正' }}</span>
        </div>
        <div v-if="item.groupName || item.senderName" class="fx-origin">
          <span class="fx-origin-chip"><em>群聊</em>{{ item.groupName || '—' }}</span>
          <span class="fx-origin-chip"><em>发送人</em>{{ item.senderName || '—' }}</span>
          <span v-if="item.fileName" class="fx-origin-chip"><em>来源文件</em>{{ item.fileName }}</span>
        </div>
        <div v-else class="fx-origin fx-origin-manual">手动上传任务（无群聊 / 发送人）</div>
        <div class="fx-task">任务：{{ item.taskName || item.formTaskId }}</div>
        <div class="fx-reason-label">异常原因</div>
        <div class="fx-reason">{{ item.reason || '生成失败，请到生成工作台检查' }}</div>
        <div class="fx-footer">
          <span class="fx-time">{{ item.reportedAt }}</span>
          <div class="fx-actions">
            <button
              v-if="!item.formTaskId.startsWith('archive-file-')"
              type="button"
              class="primary-btn fx-btn"
              @click="emit('openTask', item.formTaskId)"
            >
              去生成工作台修正 →
            </button>
            <button
              type="button"
              class="tool-btn fx-delete"
              :disabled="busyId === item.formTaskId"
              @click="emit('remove', item)"
            >
              {{ busyId === item.formTaskId ? '删除中…' : '删除' }}
            </button>
          </div>
        </div>
      </article>
    </div>
  </section>
</template>

<style scoped>
.form-exceptions {
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow-y: auto;
  padding: 18px 16px;
  border-radius: 22px;
}

.fx-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.fx-hint {
  margin-top: 9px;
  color: rgba(var(--ink-rgb), 0.42);
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
}

.fx-error {
  margin-top: 12px;
  padding: 9px 12px;
  border-radius: 10px;
  color: rgba(var(--danger-rgb), 0.95);
  background: rgba(var(--danger-rgb), 0.07);
  border: 1px solid rgba(var(--danger-rgb), 0.25);
}

.fx-refresh {
  flex: 0 0 auto;
  white-space: nowrap;
}

.fx-updated {
  margin-left: 10px;
  color: rgba(var(--ink-rgb), 0.28);
  white-space: nowrap;
}

.fx-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-top: 16px;
}

.fx-card {
  padding: 15px 16px 13px;
  border-radius: 14px;
  border: 1px solid rgba(var(--danger-rgb), 0.22);
  background: rgba(var(--danger-rgb), 0.045);
}

.fx-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.fx-source {
  color: rgba(var(--warm-rgb), 0.9);
  font-weight: 600;
  line-height: 1.5;
}

.fx-tag {
  flex: 0 0 auto;
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid rgba(var(--danger-rgb), 0.28);
  background: rgba(var(--danger-rgb), 0.1);
  color: rgba(var(--danger-rgb), 0.95);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.fx-task {
  margin-top: 7px;
  color: rgba(var(--ink-rgb), 0.76);
  line-height: 1.5;
  font-size: max(calc(10px * var(--fs, 1)), var(--fs-floor, 10px));
}

.fx-origin {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 8px;
  margin-top: 9px;
}

.fx-origin-chip {
  display: inline-flex;
  align-items: baseline;
  gap: 5px;
  padding: 3px 8px;
  border-radius: 8px;
  border: 1px solid rgba(var(--ink-rgb), 0.12);
  background: rgba(var(--ink-rgb), 0.035);
  color: rgba(var(--ink-rgb), 0.74);
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
  line-height: 1.5;
  word-break: break-word;
}

.fx-origin-chip em {
  font-style: normal;
  color: rgba(var(--ink-rgb), 0.4);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.fx-origin-manual {
  color: rgba(var(--ink-rgb), 0.42);
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
}

.fx-reason-label {
  margin-top: 12px;
  color: rgba(var(--danger-rgb), 0.95);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  letter-spacing: 0.04em;
}

.fx-reason {
  margin-top: 4px;
  padding: 9px 11px;
  border-radius: 9px;
  background: rgba(var(--ink-rgb), 0.045);
  color: rgba(var(--ink-rgb), 0.72);
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.fx-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 12px;
}

.fx-time {
  color: rgba(var(--ink-rgb), 0.36);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.fx-actions {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 8px;
}

.fx-btn,
.fx-delete {
  height: 32px;
}

.fx-delete {
  color: rgba(var(--danger-rgb), 0.95);
  border-color: rgba(var(--danger-rgb), 0.28);
}

@media (max-width: 720px) {
  .fx-footer {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>
