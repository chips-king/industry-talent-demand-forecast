<script setup lang="ts">
import { reactive, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { login } from '@/api/auth';
import { ApiError } from '@/api/types/common';
import loginCoverUrl from '@/assets/login-cover.jpg';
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
  <main class="login-cover">
    <img :src="loginCoverUrl" alt="" aria-hidden="true" class="cover-bg" />
    <div class="cover-scrim" aria-hidden="true" />

    <div class="cover-shell">
      <section class="cover-stage" aria-label="平台简介">
        <p class="cover-org">南京工业职业技术大学</p>
        <h1 class="cover-title">长三角产业数据与人才需求预测平台</h1>
        <p class="cover-lead">
          聚焦江苏、浙江、上海、安徽软件与信息服务业岗位需求、技能演进与产教课程协同决策。
        </p>
        <div class="cover-divider" aria-hidden="true" />
        <p class="cover-footer">产教融合人才供需分析与教学决策支持系统</p>
      </section>

      <section class="login-panel" aria-label="账号认证登录">
        <header class="panel-header">
          <h2 class="panel-title">账号登录</h2>
          <p class="panel-subtitle">使用校内授权账号进入分析与教学工作台</p>
        </header>

        <el-alert
          v-if="errorText"
          data-testid="login-error"
          :title="errorText"
          type="error"
          show-icon
          :closable="false"
          class="login-alert"
        />

        <el-form label-position="top" size="large" @submit.prevent="handleSubmit">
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
      </section>
    </div>
  </main>
</template>

<style scoped>
.login-cover {
  position: relative;
  min-height: 100vh;
  min-height: 100dvh;
  width: 100%;
  overflow-x: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  background-color: #081829;
  color: #f8fafc;
}

.cover-bg {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: center;
  pointer-events: none;
  user-select: none;
}

.cover-scrim {
  position: absolute;
  inset: 0;
  pointer-events: none;
  background:
    linear-gradient(
      95deg,
      rgba(6, 17, 31, 0.88) 0%,
      rgba(8, 24, 41, 0.72) 44%,
      rgba(10, 29, 51, 0.42) 72%,
      rgba(8, 24, 41, 0.62) 100%
    ),
    radial-gradient(circle at 82% 24%, rgba(56, 189, 248, 0.12), transparent 52%);
}

.cover-shell {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 1240px;
  margin: 0 auto;
  padding: 48px clamp(24px, 5vw, 64px);
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(340px, 420px);
  align-items: center;
  gap: clamp(32px, 5vw, 80px);
  box-sizing: border-box;
}

.cover-stage {
  max-width: 600px;
}

.cover-org {
  margin: 0 0 18px;
  font-size: 15px;
  font-weight: 500;
  letter-spacing: 0.08em;
  color: #bae6fd;
}

.cover-title {
  margin: 0;
  font-size: clamp(2rem, 3.6vw, 3.1rem);
  font-weight: 700;
  line-height: 1.22;
  letter-spacing: -0.01em;
  color: #f8fafc;
  text-shadow: 0 2px 24px rgba(4, 12, 24, 0.45);
}

.cover-lead {
  margin: 22px 0 0;
  max-width: 520px;
  font-size: 16px;
  line-height: 1.75;
  color: #cbd5e1;
}

.cover-divider {
  width: 56px;
  height: 2px;
  margin: 28px 0 18px;
  background: linear-gradient(90deg, #38bdf8 0%, rgba(245, 158, 11, 0.78) 100%);
  border-radius: 1px;
}

.cover-footer {
  margin: 0;
  font-size: 14px;
  letter-spacing: 0.03em;
  color: #94a3b8;
}

.login-panel {
  width: 100%;
  box-sizing: border-box;
  padding: 36px 32px 32px;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.96);
  border: 1px solid rgba(226, 232, 240, 0.85);
  box-shadow:
    0 24px 60px rgba(4, 12, 24, 0.48),
    0 4px 16px rgba(15, 41, 66, 0.18);
  backdrop-filter: blur(14px);
  color: #0f172a;
}

.panel-header {
  margin-bottom: 24px;
}

.panel-title {
  margin: 0;
  font-size: 22px;
  font-weight: 600;
  line-height: 1.3;
  color: #0f2942;
}

.panel-subtitle {
  margin: 6px 0 0;
  font-size: 14px;
  line-height: 1.5;
  color: #475569;
}

.login-alert {
  margin-bottom: 18px;
}

.login-btn {
  width: 100%;
  height: 44px;
  margin-top: 8px;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 0.04em;
  background-color: #0f2942;
  border-color: #0f2942;
  transition:
    background-color 0.2s ease,
    border-color 0.2s ease,
    box-shadow 0.2s ease,
    transform 0.2s ease;
}

.login-btn:hover,
.login-btn:focus-visible {
  background-color: #1a3f66;
  border-color: #1a3f66;
  box-shadow: 0 8px 20px rgba(15, 41, 66, 0.24);
}

.login-btn:active {
  transform: translateY(1px);
}

.login-panel :deep(.el-form-item__label) {
  font-size: 14px;
  font-weight: 500;
  color: #1e293b;
}

.login-panel :deep(.el-input__wrapper) {
  transition: box-shadow 0.2s ease;
}

@media (max-width: 960px) {
  .login-cover {
    align-items: flex-start;
  }

  .cover-scrim {
    background:
      linear-gradient(
        180deg,
        rgba(6, 17, 31, 0.84) 0%,
        rgba(8, 24, 41, 0.72) 52%,
        rgba(8, 24, 41, 0.88) 100%
      );
  }

  .cover-shell {
    grid-template-columns: minmax(0, 1fr);
    padding: 40px 20px 48px;
    gap: 28px;
  }

  .cover-stage {
    max-width: 100%;
  }

  .cover-org {
    margin-bottom: 12px;
    font-size: 14px;
  }

  .cover-title {
    font-size: clamp(1.65rem, 6.4vw, 2.25rem);
  }

  .cover-lead {
    margin-top: 14px;
    font-size: 15px;
    line-height: 1.65;
  }

  .cover-divider {
    margin: 20px 0 12px;
  }

  .login-panel {
    max-width: 440px;
    padding: 28px 22px 24px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .login-btn,
  .login-panel :deep(.el-input__wrapper) {
    transition: none;
  }

  .login-btn:active {
    transform: none;
  }
}
</style>
