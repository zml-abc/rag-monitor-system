import { createRouter, createWebHashHistory } from 'vue-router'
import MonitorLayout from '@/layouts/MonitorLayout.vue'
import OverviewView from '@/views/OverviewView.vue'
import TestView from '@/views/TestView.vue'
import KnowledgeView from '@/views/KnowledgeView.vue'
import CaptureView from '@/views/CaptureView.vue'
import ReplyView from '@/views/ReplyView.vue'
import SettingsView from '@/views/SettingsView.vue'
import WorkbenchView from '@/views/WorkbenchView.vue'
import WelcomeView from '@/views/WelcomeView.vue'

const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    // 入口开屏：全屏沉浸式光影视差动画，点「进入工作台」直接进工作台（无登录）
    { path: '/', name: 'welcome', component: WelcomeView, meta: { public: true } },
    // 登录已取消：旧的 /login 地址回到新的开屏入口
    { path: '/login', redirect: '/' },
    { path: '/workbench', component: WorkbenchView, meta: { public: true } },
    {
      path: '/monitor',
      component: MonitorLayout,
      children: [
        { path: '', redirect: '/overview' },
        { path: '/overview', component: OverviewView, meta: { tab: 'overview' } },
        { path: '/test', component: TestView, meta: { tab: 'test' } },
        { path: '/knowledge', component: KnowledgeView, meta: { tab: 'knowledge' } },
        { path: '/capture', component: CaptureView, meta: { tab: 'capture' } },
        { path: '/reply', component: ReplyView, meta: { tab: 'reply' } },
        { path: '/settings', component: SettingsView, meta: { tab: 'settings' } },
      ],
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

export default router
