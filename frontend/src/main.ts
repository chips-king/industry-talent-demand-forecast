import { createApp } from 'vue';
import { createPinia } from 'pinia';
import ElementPlus from 'element-plus';
import zhCn from 'element-plus/es/locale/lang/zh-cn';
import 'element-plus/dist/index.css';
import App from '@/App.vue';
import router from '@/router';
import { configureApiClientAuth } from '@/api/client';
import { useAuthStore } from '@/stores/auth';
import '@/styles/main.css';

const app = createApp(App);
const pinia = createPinia();

app.use(pinia);

const authStore = useAuthStore(pinia);
configureApiClientAuth({
  getToken: () => authStore.accessToken,
  onUnauthorized: () => {
    authStore.clearSession();
    if (router.currentRoute.value.path !== '/login') {
      void router.push({
        path: '/login',
        query: { redirect: router.currentRoute.value.fullPath }
      });
    }
  }
});

app.use(router);
app.use(ElementPlus, { locale: zhCn });
app.mount('#app');
