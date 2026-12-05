<script setup lang="ts">
import { reactive, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { login } from '@/api/auth';
import { ApiError } from '@/api/types/common';
import { useAuthStore } from '@/stores/auth';

const route = useRoute();
const router = useRouter();
const authStore = useAuthStore();

const form = reactive({
  accountKey: '',
  password: ''
});
const loading = ref(false);
const errorText = ref('');

async function handleSubmit(): Promise<void> {
  errorText.value = '';
  if (!form.accountKey.trim() || !form.password) {
    errorText.value = '请输入账号与密码';
    return;
  }

  loading.value = true;
  try {
    const session = await login(form.accountKey.trim(), form.password);
    authStore.setSession(session);
    const rawRedirect =
      typeof route.query.redirect === 'string' && route.query.redirect.startsWith('/')
        ? route.query.redirect
        : '';
    const redirect =
      rawRedirect && (rawRedirect !== '/dashboard' || authStore.hasPermission('dashboard:read'))
        ? rawRedirect
        : authStore.defaultRoute;
    await router.push(redirect);
  } catch (err: unknown) {
    if (err instanceof ApiError) {
      errorText.value = err.requestId ? `${err.message} (requestId: ${err.requestId})` : err.message;
    } else {
      errorText.value = err instanceof Error ? err.message : '登录失败';
    }
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <div class="login-page">
    <el-card class="login-card" shadow="always">
      <template #header>
        <div class="login-title">长三角软件与信息服务业人才需求预测系统</div>
        <div class="login-subtitle">账号认证登录</div>
      </template>

      <el-alert
        v-if="errorText"
        data-testid="login-error"
        :title="errorText"
        type="error"
        show-icon
        :closable="false"
        class="login-alert"
      />

      <el-form label-position="top" @submit.prevent="handleSubmit">
        <el-form-item label="账号">
          <el-input
            v-model="form.accountKey"
            data-testid="login-account"
            placeholder="请输入校内账号"
            autocomplete="username"
          />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            data-testid="login-password"
            type="password"
            show-password
            placeholder="请输入密码"
            autocomplete="current-password"
          />
        </el-form-item>
        <el-button
          data-testid="login-submit"
          type="primary"
          :loading="loading"
          class="login-btn"
          native-type="submit"
          @click="handleSubmit"
        >
          登录系统
        </el-button>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #0f2942 0%, #1d4e89 100%);
  padding: 24px;
}

.login-card {
  width: 100%;
  max-width: 420px;
}

.login-title {
  font-size: 17px;
  font-weight: 600;
  color: #0f2942;
}

.login-subtitle {
  margin-top: 4px;
  font-size: 12px;
  color: #6b7280;
}

.login-alert {
  margin-bottom: 16px;
}

.login-btn {
  width: 100%;
  margin-top: 8px;
}
</style>
