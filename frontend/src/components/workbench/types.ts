/** 工作台左侧玻璃菜单的一项。 */
export interface RailItem {
  key: string
  label: string
  icon: string
  en?: string
  idx?: string
  pending?: boolean
  section: 'core' | 'tools'
}

/** 工作台字号档位。 */
export type FontSize = 'normal' | 'large' | 'xlarge'

/** 与 DSH 工作台一致的默认菜单。 */
export const DEFAULT_RAIL_ITEMS: RailItem[] = [
  { key: 'tasks', label: '任务管理', icon: 'tasks', en: 'tasks', section: 'core' },
  { key: 'form', label: '自动表单生成', icon: 'form', idx: '01', section: 'core' },
  { key: 'monitor', label: 'AI 自动回复监测', icon: 'monitor', idx: '02', section: 'core' },
  { key: 'bot', label: '机器人状态', icon: 'bot', section: 'core' },
  { key: 'tools', label: '快捷工具', icon: 'tools', en: 'tools', section: 'tools' },
  { key: 'recent', label: '最近使用', icon: 'clock', en: 'recent', section: 'tools' },
]
