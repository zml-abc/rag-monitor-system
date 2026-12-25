<script setup lang="ts">
import type { ArchiveFileTaskView } from '@/api/archive'

defineProps<{
  items: ArchiveFileTaskView[]
  loading: boolean
  error: string
  refreshing: boolean
  refreshedAt: string
  busyId: number | null
}>()

const emit = defineEmits<{
  process: [task: ArchiveFileTaskView]
  remove: [task: ArchiveFileTaskView]
  refresh: []
}>()

function formatSize(bytes: number): string {
  if (!bytes) return '-'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}
</script>

<template>
  <section class="panel glass form-unprocessed" aria-label="文件未处理">
    <div class="fu-head">
      <div>
        <div class="panel-title">文件未处理</div>
        <div class="panel-sub">{{ items.length }} files · waiting for manual process</div>
      </div>
      <button type="button" class="tool-btn fu-refresh" :disabled="refreshing" @click="emit('refresh')">
        {{ refreshing ? '刷新中…' : '刷新' }}
      </button>
    </div>

    <div class="fu-hint">
      项目关闭期间收到的文件，点击「处理」后才会下载解析，并按缺项结果回群。折旧、摊销等非入固文件也列在这里，不解析、不回群，请自行处理。
      <span class="fu-updated">最近刷新：{{ refreshedAt || '—' }}</span>
    </div>
    <div v-if="error" class="fu-error" role="alert">{{ error }}</div>

    <div v-if="loading" class="empty-state">正在读取未处理文件…</div>
    <div v-else-if="!items.length" class="empty-state">暂无未处理文件。运行期间新发的文件仍会自动解析。</div>
    <div v-else class="fu-list">
      <article v-for="item in items" :key="item.id" class="fu-card">
        <div class="fu-card-head">
          <div class="fu-source">{{ item.fileName || '未命名文件' }}</div>
          <span class="fu-tag">{{ item.parseStatus === 'out_of_scope' ? '不在解析范围' : '待人工处理' }}</span>
        </div>
        <div class="fu-origin">
          <span class="fu-origin-chip"><em>群聊</em>{{ item.groupName || '—' }}</span>
          <span class="fu-origin-chip"><em>发送人</em>{{ item.senderName || '—' }}</span>
          <span class="fu-origin-chip"><em>大小</em>{{ formatSize(item.fileSize) }}</span>
        </div>
        <div class="fu-reason">{{ item.parseError || '停机期间收到，等待人工处理' }}</div>
        <div class="fu-footer">
          <span class="fu-time">{{ item.messageTime || item.createdAt }}</span>
          <div class="fu-actions">
            <button
              v-if="item.parseStatus !== 'out_of_scope'"
              type="button"
              class="primary-btn fu-btn"
              :disabled="busyId === item.id"
              @click="emit('process', item)"
            >
              {{ busyId === item.id ? '处理中…' : '处理' }}
            </button>
            <button
              type="button"
              class="tool-btn fu-delete"
              :disabled="busyId === item.id"
              @click="emit('remove', item)"
            >
              删除
            </button>
          </div>
        </div>
      </article>
    </div>
  </section>
</template>

<style scoped>
.form-unprocessed {
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow-y: auto;
  padding: 18px 16px;
  border-radius: 22px;
}

.fu-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.fu-hint {
  margin-top: 9px;
  color: rgba(var(--ink-rgb), 0.42);
  font-size: max(calc(9px * var(--fs, 1)), var(--fs-floor, 9px));
}

.fu-error {
  margin-top: 12px;
  padding: 9px 12px;
  border-radius: 10px;
  color: rgba(var(--danger-rgb), 0.95);
  background: rgba(var(--danger-rgb), 0.07);
  border: 1px solid rgba(var(--danger-rgb), 0.25);
}

.fu-refresh {
  flex: 0 0 auto;
  white-space: nowrap;
}

.fu-updated {
  margin-left: 10px;
  color: rgba(var(--ink-rgb), 0.28);
  white-space: nowrap;
}

.fu-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-top: 16px;
}

.fu-card {
  padding: 15px 16px 13px;
  border-radius: 14px;
  border: 1px solid rgba(var(--warm-rgb), 0.22);
  background: rgba(var(--warm-rgb), 0.045);
}

.fu-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.fu-source {
  color: rgba(var(--warm-rgb), 0.9);
  font-weight: 600;
  line-height: 1.5;
  word-break: break-word;
}

.fu-tag {
  flex: 0 0 auto;
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid rgba(var(--warm-rgb), 0.28);
  background: rgba(var(--warm-rgb), 0.1);
  color: rgba(var(--warm-rgb), 0.95);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.fu-origin {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 8px;
  margin-top: 9px;
}

.fu-origin-chip {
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

.fu-origin-chip em {
  font-style: normal;
  color: rgba(var(--ink-rgb), 0.4);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.fu-reason {
  margin-top: 12px;
  padding: 9px 11px;
  border-radius: 9px;
  background: rgba(var(--ink-rgb), 0.045);
  color: rgba(var(--ink-rgb), 0.72);
  line-height: 1.7;
}

.fu-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 12px;
}

.fu-time {
  color: rgba(var(--ink-rgb), 0.36);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
}

.fu-actions {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 8px;
}

.fu-btn,
.fu-delete {
  height: 32px;
}

.fu-delete {
  color: rgba(var(--danger-rgb), 0.95);
  border-color: rgba(var(--danger-rgb), 0.28);
}

@media (max-width: 720px) {
  .fu-footer {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>
