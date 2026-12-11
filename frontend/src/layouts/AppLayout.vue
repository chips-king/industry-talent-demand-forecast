<script setup lang="ts">
import { computed } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { logout } from '@/api/auth';
import { useAuthStore } from '@/stores/auth';

const route = useRoute();
const router = useRouter();
const authStore = useAuthStore();

const activeMenu = computed(() => route.path);
const currentUserLabel = computed(
  () => authStore.session?.displayName || authStore.session?.accountKey || '未登录访客'
);

function canMenu(...permissionCodes: string[]): boolean {
  return !authStore.session || authStore.hasAnyPermission(...permissionCodes);
}

const canDataMenu = computed(() => canMenu('data_source:read', 'ingestion:read', 'quality:read'));
const canAnalysisMenu = computed(() => canMenu('posting:read', 'skill:read', 'forecast:read'));
const canTeachingMenu = computed(() =>
  canMenu(
    'program_adjustment:read',
    'curriculum:read',
    'course:read',
    'course_submission:read',
    'practice_project:read'
  )
);
const canSettingsMenu = computed(() =>
  canMenu('user:read', 'role:read', 'critical_operation:read', 'system_config:read', 'model_config:read', 'audit:read')
);

async function handleLogout(): Promise<void> {
  try {
    await logout();
  } catch {
    // clear local session regardless of remote logout state
  } finally {
    authStore.clearSession();
    await router.push('/login');
  }
}
</script>

<template>
  <el-container class="app-shell">
    <el-aside width="236px" class="app-aside">
      <div class="brand-header">
        <div class="brand-title">产业数据与人才预测</div>
        <div class="brand-subtitle">长三角软件与信息服务业</div>
      </div>
      <el-menu
        :default-active="activeMenu"
        router
        background-color="#0f2942"
        text-color="#c9d6e4"
        active-text-color="#ffffff"
        class="app-menu"
      >
        <el-menu-item v-if="canMenu('dashboard:read')" index="/dashboard">产业总览大屏</el-menu-item>

        <el-sub-menu v-if="canDataMenu" index="data">
          <template #title>产业数据中心</template>
          <el-menu-item v-if="canMenu('data_source:read', 'ingestion:read')" index="/data/sources">数据源与采集</el-menu-item>
          <el-menu-item v-if="canMenu('quality:read')" index="/data/quality">质量治理与归并</el-menu-item>
        </el-sub-menu>

        <el-sub-menu v-if="canAnalysisMenu" index="analysis">
          <template #title>技能与需求预测</template>
          <el-menu-item v-if="canMenu('posting:read')" index="/analysis/postings">招聘多维分析</el-menu-item>
          <el-menu-item v-if="canMenu('skill:read')" index="/analysis/skills">岗位技能抽取</el-menu-item>
          <el-menu-item v-if="canMenu('forecast:read')" index="/analysis/forecasts">人才需求预测</el-menu-item>
        </el-sub-menu>

        <el-sub-menu v-if="canTeachingMenu" index="teaching">
          <template #title>教学协同闭环</template>
          <el-menu-item v-if="canMenu('program_adjustment:read')" index="/teaching/programs">专业动态调整</el-menu-item>
          <el-menu-item v-if="canMenu('curriculum:read', 'course:read', 'course_submission:read')" index="/teaching/courses">课程体系与更新</el-menu-item>
          <el-menu-item v-if="canMenu('practice_project:read')" index="/teaching/projects">实践项目建设</el-menu-item>
        </el-sub-menu>

        <el-menu-item v-if="canMenu('report:read')" index="/reports">分析与年度报告</el-menu-item>

        <el-sub-menu v-if="canSettingsMenu" index="settings">
          <template #title>系统与安全审计</template>
          <el-menu-item v-if="canMenu('user:read', 'role:read', 'critical_operation:read')" index="/settings/users">用户权限与复核</el-menu-item>
          <el-menu-item v-if="canMenu('system_config:read')" index="/settings/params">系统参数配置</el-menu-item>
          <el-menu-item v-if="canMenu('model_config:read')" index="/settings/models">AI 模型与密钥配置</el-menu-item>
          <el-menu-item v-if="canMenu('audit:read')" index="/settings/audit">安全操作审计</el-menu-item>
        </el-sub-menu>
      </el-menu>
    </el-aside>

    <el-container class="app-body">
      <el-header class="app-header">
        <div class="header-title">{{ route.meta.title || '工作台' }}</div>
        <div class="header-actions">
          <span class="user-badge">{{ currentUserLabel }}</span>
          <el-button size="small" type="default" data-testid="logout-btn" @click="handleLogout">退出登录</el-button>
        </div>
      </el-header>

      <el-main class="app-main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.app-shell {
  min-height: 100vh;
}

.app-aside {
  background-color: #0f2942;
  color: #ffffff;
  display: flex;
  flex-direction: column;
}

.brand-header {
  padding: 20px 18px 16px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.1);
}

.brand-title {
  font-size: 16px;
  font-weight: 600;
  color: #ffffff;
}

.brand-subtitle {
  margin-top: 4px;
  font-size: 12px;
  color: #9eb6ce;
}

.app-menu {
  border-right: none;
  flex: 1;
}

.app-header {
  height: 56px;
  background-color: #ffffff;
  border-bottom: 1px solid #e4e7ed;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 24px;
}

.header-title {
  font-size: 16px;
  font-weight: 600;
  color: #1f2937;
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.user-badge {
  font-size: 14px;
  color: #4b5563;
}

.app-body {
  min-width: 0;
}

.app-main {
  background-color: #f5f7fa;
  padding: 20px 24px;
  min-width: 0;
}
</style>
