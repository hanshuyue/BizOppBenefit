import { createApp } from 'vue'
import 'element-plus/dist/index.css'
import App from './App.vue'
import Mobile from './Mobile.vue'
import { installElementComponents } from './element'

const app = createApp(location.pathname.replace(/\/$/, '') === '/mobile' ? Mobile : App)
installElementComponents(app)
app.mount('#app')
