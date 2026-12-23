import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import './assets/design.css'
import './assets/monitor.css'
import './assets/vue.css'
import './style.css'
import './assets/theme.css'
import App from './App.vue'
import router from './router'

const app = createApp(App)
document.body.dataset.page = 'monitor'
app.use(createPinia())
app.use(router)
app.use(ElementPlus)
app.mount('#app')
