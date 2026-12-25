<script setup lang="ts">
import { computed } from 'vue'
import WbIcon from './WbIcon.vue'
import { DEFAULT_RAIL_ITEMS, type FontSize, type RailItem } from './types'
import { useBotStatusStore } from '@/stores/botStatus'

const props = withDefaults(
  defineProps<{
    items?: RailItem[]
    title?: string
    subtitle?: string
  }>(),
  {
    items: () => DEFAULT_RAIL_ITEMS,
    title: '工作台',
    subtitle: 'workbench',
  },
)

/** 当前选中的菜单键。 */
const active = defineModel<string>('active', { default: 'tasks' })
/** 是否开启鼠标粒子特效。 */
const effects = defineModel<boolean>('effects', { default: false })
/** 字号档位。 */
const fontSize = defineModel<FontSize>('fontSize', { default: 'normal' })
/** 浅色 / 深色主题。 */
const theme = defineModel<'dark' | 'light'>('theme', { default: 'dark' })

const FONT_OPTIONS: Array<{ key: FontSize; label: string }> = [
  { key: 'normal', label: '标准' },
  { key: 'large', label: '大' },
  { key: 'xlarge', label: '特大' },
]

const coreItems = computed(() => props.items.filter((item) => item.section === 'core'))
const toolItems = computed(() => props.items.filter((item) => item.section === 'tools'))
const botStatus = useBotStatusStore()

</script>

<template>
  <aside class="rail glass" :aria-label="title">
    <div class="brand">
      <div class="brand-mark">
        <WbIcon name="brand" :size="17" />
      </div>
      <div>
        <div class="brand-title">{{ title }}</div>
        <div class="brand-sub">{{ subtitle }}</div>
      </div>
    </div>

    <nav class="nav" aria-label="主导航">
      <div class="nav-label">核心功能 / core</div>
      <button
        v-for="item in coreItems"
        :key="item.key"
        type="button"
        class="nav-item"
        :class="{ active: active === item.key, core: item.pending, 'bot-nav': item.key === 'tasks' }"
        :aria-current="active === item.key ? 'page' : undefined"
        :title="
          item.key === 'tasks'
            ? `${item.label}：${botStatus.health.title}（${botStatus.health.detail}）`
            : item.pending
              ? `待接入 · ${item.label}`
              : item.label
        "
        @click="active = item.key"
      >
        <WbIcon :name="item.icon" :size="16" />
        <span>{{ item.label }}</span>
        <span
          v-if="item.key === 'tasks'"
          class="bot-badge"
          :class="botStatus.health.tone"
          :aria-label="`机器人状态：${botStatus.health.badge}`"
        >
          <i :class="{ pulsing: botStatus.health.pulsing }" aria-hidden="true"></i>{{ botStatus.health.shortBadge }}
        </span>
        <span v-else-if="item.idx" class="slot-index">{{ item.idx }}</span>
        <span v-else-if="item.en" class="en">{{ item.en }}</span>
        <span v-if="item.pending" class="hollow-dot" aria-hidden="true"></span>
      </button>

      <div class="nav-label">工具 / tools</div>
      <button
        v-for="item in toolItems"
        :key="item.key"
        type="button"
        class="nav-item"
        :class="{ active: active === item.key }"
        :aria-current="active === item.key ? 'page' : undefined"
        :title="item.label"
        @click="active = item.key"
      >
        <WbIcon :name="item.icon" :size="16" />
        <span>{{ item.label }}</span>
        <span v-if="item.en" class="en">{{ item.en }}</span>
      </button>
    </nav>

    <div class="rail-bottom">
      <div class="appearance font-size-row">
        <WbIcon name="text" :size="15" />
        <span>字体大小</span>
        <div class="font-options" role="group" aria-label="字体大小">
          <button
            v-for="option in FONT_OPTIONS"
            :key="option.key"
            type="button"
            :class="{ on: fontSize === option.key }"
            :aria-pressed="fontSize === option.key"
            @click="fontSize = option.key"
          >
            {{ option.label }}
          </button>
        </div>
      </div>
      <button
        type="button"
        class="appearance"
        role="switch"
        :aria-checked="theme === 'light'"
        title="切换浅色 / 深色模式"
        @click="theme = theme === 'light' ? 'dark' : 'light'"
      >
        <WbIcon name="moon" :size="15" />
        <span>浅色模式</span>
        <span class="sw" :class="{ on: theme === 'light' }" aria-hidden="true"></span>
      </button>
      <button
        type="button"
        class="appearance"
        role="switch"
        :aria-checked="effects"
        title="增加特效"
        @click="effects = !effects"
      >
        <WbIcon name="spark" :size="15" />
        <span>增加特效</span>
        <span class="sw" :class="{ on: effects }" aria-hidden="true"></span>
      </button>
      <div class="account-wrap">
        <div class="who local-who" aria-label="本地工作台">
          <div class="avatar">本</div>
          <div class="who-copy">
            <div class="who-name">本地工作台</div>
            <div class="who-sub">数据保存在本机</div>
          </div>
        </div>
      </div>
    </div>
  </aside>
</template>

<style scoped>
.rail {
  overflow-x: hidden;
}

.nav-item,
.appearance {
  font-family: inherit;
  cursor: pointer;
}

.appearance.font-size-row {
  height: 38px;
  padding: 0 9px;
  gap: 8px;
  font-size: 10.5px;
  cursor: default;
}

.font-options {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 2px;
  padding: 2px;
  border-radius: 8px;
  border: 1px solid rgba(var(--ink-rgb), 0.1);
  background: rgba(var(--ink-rgb), 0.04);
}

.font-options button {
  height: 19px;
  padding: 0 6px;
  border: 0;
  border-radius: 6px;
  background: none;
  color: rgba(var(--ink-rgb), 0.52);
  font-family: inherit;
  font-size: 9px;
  line-height: 1;
  cursor: pointer;
}

.font-options button:hover {
  color: rgba(var(--ink-rgb), 0.82);
}

.font-options button.on {
  color: rgba(var(--warm-rgb), 0.96);
  background: rgba(var(--warm-rgb), 0.16);
}

.nav-item {
  background: none;
  text-align: left;
}

.nav-item.bot-nav {
  gap: 8px;
  padding-left: 9px;
  padding-right: 9px;
}

.bot-badge {
  flex: 0 0 auto;
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 6px;
  border-radius: 999px;
  border: 1px solid rgba(var(--ink-rgb), 0.14);
  background: rgba(var(--ink-rgb), 0.04);
  color: rgba(var(--ink-rgb), 0.58);
  font-size: max(calc(8px * var(--fs, 1)), var(--fs-floor, 8px));
  line-height: 1.35;
  letter-spacing: 0.02em;
  white-space: nowrap;
}

.bot-badge i {
  width: 7px;
  height: 7px;
  flex: 0 0 auto;
  border-radius: 50%;
  background: currentColor;
}

.bot-badge.ok {
  color: rgba(var(--aqua-rgb), 0.96);
  border-color: rgba(var(--aqua-rgb), 0.3);
  background: rgba(var(--aqua-rgb), 0.09);
}

.bot-badge.ok i {
  background: #1f9d6a;
  box-shadow: 0 0 8px rgba(31, 157, 106, 0.7);
}

.bot-badge.warn {
  color: rgba(var(--warm-rgb), 0.96);
  border-color: rgba(var(--warm-rgb), 0.32);
  background: rgba(var(--warm-rgb), 0.1);
}

.bot-badge.danger {
  color: rgba(var(--danger-rgb), 0.98);
  border-color: rgba(var(--danger-rgb), 0.34);
  background: rgba(var(--danger-rgb), 0.1);
}

.bot-badge i.pulsing {
  animation: rail-bot-pulse 1.8s ease-in-out infinite;
}

@keyframes rail-bot-pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.42;
    transform: scale(0.72);
  }
}

.appearance {
  width: 100%;
  background: none;
  border: 0;
  text-align: left;
}

.appearance:hover {
  background: rgba(var(--ink-rgb), 0.05);
}

.appearance .sw {
  position: relative;
  flex: 0 0 auto;
  width: 26px;
  height: 15px;
  margin-left: auto;
  border-radius: 999px;
  border: 1px solid rgba(var(--ink-rgb), 0.16);
  background: rgba(var(--ink-rgb), 0.05);
  transition: background 0.18s ease, border-color 0.18s ease;
}

.appearance .sw::after {
  content: '';
  position: absolute;
  top: 2px;
  left: 2px;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: rgba(var(--ink-rgb), 0.45);
  transition: left 0.18s ease, background 0.18s ease;
}

.appearance .sw.on {
  background: rgba(var(--warm-rgb), 0.2);
  border-color: rgba(var(--warm-rgb), 0.4);
}

.appearance .sw.on::after {
  left: 13px;
  background: rgba(255, 246, 226, 0.9);
}

/* ---------- 账号卡片 ---------- */
.account-wrap {
  position: relative;
  margin-top: 2px;
}

.who {
  width: 100%;
  border: 0;
  border-radius: 12px;
  background: none;
  text-align: left;
  font-family: inherit;
  color: inherit;
  cursor: pointer;
}

.who:hover {
  background: rgba(var(--ink-rgb), 0.04);
}

.who.local-who,
.who.local-who:hover {
  cursor: default;
  background: none;
}

.who:focus-visible {
  outline: 1px solid rgba(var(--warm-rgb), 0.6);
  outline-offset: 2px;
}

.who-copy {
  flex: 1;
  min-width: 0;
}

.who-caret {
  width: 5px;
  height: 5px;
  flex: 0 0 auto;
  margin-left: auto;
  border-right: 1px solid rgba(var(--ink-rgb), 0.35);
  border-bottom: 1px solid rgba(var(--ink-rgb), 0.35);
  transform: rotate(-135deg);
  transition: transform 0.18s ease;
}

.who[aria-expanded='true'] .who-caret {
  transform: rotate(45deg);
}

.account-card {
  position: absolute;
  left: 0;
  right: 0;
  bottom: calc(100% + 8px);
  z-index: 8;
  padding: 12px;
  border-radius: 16px;
  border: 1px solid rgba(var(--ink-rgb), 0.12);
  background: rgba(var(--surface-rgb), 0.94);
  box-shadow: 0 18px 42px rgba(0, 10, 18, 0.28);
  backdrop-filter: blur(22px) saturate(120%);
  -webkit-backdrop-filter: blur(22px) saturate(120%);
  animation: account-in 0.16s ease-out;
  transform-origin: bottom center;
}

@keyframes account-in {
  from {
    opacity: 0;
    transform: translateY(6px) scale(0.98);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

.account-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.account-avatar {
  width: 30px;
  height: 30px;
  flex: 0 0 30px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  border: 1px solid rgba(var(--ink-rgb), 0.12);
  background: rgba(var(--ink-rgb), 0.08);
  color: rgba(var(--ink-rgb), 0.8);
  font-size: 10px;
}

.account-id {
  flex: 1;
  min-width: 0;
}

.account-name {
  font-family: var(--font-display);
  font-size: 13px;
  letter-spacing: 0.06em;
  color: rgba(var(--ink-rgb), 0.92);
}

.account-role {
  margin-top: 2px;
  font-size: 9.5px;
  letter-spacing: 0.04em;
  color: rgba(var(--ink-rgb), 0.44);
}

.account-status {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 6px;
  border-radius: 999px;
  border: 1px solid rgba(var(--ink-rgb), 0.12);
  font-size: 8.5px;
  letter-spacing: 0.02em;
  white-space: nowrap;
  color: rgba(var(--ink-rgb), 0.5);
}

.account-status i {
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: rgba(var(--ink-rgb), 0.35);
}

.account-status.on {
  border-color: rgba(var(--aqua-rgb), 0.25);
  background: rgba(var(--aqua-rgb), 0.08);
  color: rgba(var(--aqua-rgb), 0.9);
}

.account-status.on i {
  background: rgba(var(--aqua-rgb), 0.9);
}

.account-meta {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 10px;
  padding-top: 9px;
  border-top: 1px solid rgba(var(--ink-rgb), 0.08);
}

.account-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 10.5px;
}

.account-row span {
  color: rgba(var(--ink-rgb), 0.44);
}

.account-row strong {
  font-weight: 400;
  color: rgba(var(--ink-rgb), 0.78);
}

.account-action {
  width: 100%;
  height: 30px;
  margin-top: 10px;
  border-radius: 8px;
  border: 1px solid rgba(var(--ink-rgb), 0.16);
  background: rgba(var(--ink-rgb), 0.04);
  color: rgba(var(--ink-rgb), 0.72);
  font-family: inherit;
  font-size: 10.5px;
  letter-spacing: 0.04em;
  cursor: pointer;
}

.account-action:hover {
  background: rgba(var(--ink-rgb), 0.08);
  color: rgba(var(--ink-rgb), 0.9);
}

.account-action.primary {
  border-color: rgba(var(--warm-rgb), 0.4);
  background: rgba(var(--warm-rgb), 0.14);
  color: rgba(var(--warm-rgb), 0.95);
}

.account-action.primary:hover {
  background: rgba(var(--warm-rgb), 0.22);
}

.account-action.logout {
  border-color: rgba(var(--danger-rgb), 0.28);
  background: rgba(var(--danger-rgb), 0.07);
  color: rgba(var(--danger-rgb), 0.95);
}

.account-action.logout:hover {
  background: rgba(var(--danger-rgb), 0.12);
  color: rgba(var(--danger-rgb), 1);
}

.account-action:disabled {
  opacity: 0.6;
  cursor: default;
}

.account-version {
  margin-top: 8px;
  text-align: center;
  font-size: 7px;
  letter-spacing: 0.18em;
  color: rgba(var(--ink-rgb), 0.24);
}

@media (max-width: 1440px) {
  .nav-item {
    gap: 7px;
    padding-left: 9px;
    padding-right: 9px;
  }

  .nav-item.bot-nav {
    gap: 5px;
    padding-left: 8px;
    padding-right: 7px;
  }

  .nav-item.bot-nav > span:not(.bot-badge) {
    letter-spacing: 0;
  }

  .bot-badge {
    gap: 3px;
    padding: 2px 4px;
    font-size: max(calc(8px * var(--fs, 1)), 10px);
  }
}

@media (prefers-reduced-motion: reduce) {
  .bot-badge i.pulsing {
    animation: none;
  }
}
</style>
