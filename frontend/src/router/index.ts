import {
  createRouter,
  createWebHistory,
  type RouteRecordRaw,
  type Router,
  type RouterHistory
} from 'vue-router';
import AppLayout from '@/layouts/AppLayout.vue';
import LoginView from '@/views/login/LoginView.vue';
import DashboardView from '@/views/dashboard/DashboardView.vue';
import SourcesView from '@/views/data/SourcesView.vue';
import QualityView from '@/views/data/QualityView.vue';
import PostingsView from '@/views/analysis/PostingsView.vue';
import SkillsView from '@/views/analysis/SkillsView.vue';
import ForecastsView from '@/views/analysis/ForecastsView.vue';
import ProgramsView from '@/views/teaching/ProgramsView.vue';
import CoursesView from '@/views/teaching/CoursesView.vue';
import ProjectsView from '@/views/teaching/ProjectsView.vue';
import ReportsView from '@/views/reports/ReportsView.vue';
import UsersView from '@/views/settings/UsersView.vue';
import ParamsView from '@/views/settings/ParamsView.vue';
import ModelsView from '@/views/settings/ModelsView.vue';
import AuditView from '@/views/settings/AuditView.vue';
import { useAuthStore } from '@/stores/auth';

export const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: LoginView,
    meta: { public: true, title: '系统登录' }
  },
  {
    path: '/',
    component: AppLayout,
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'dashboard',
        component: DashboardView,
        meta: { title: '长三角产业与人才需求总览大屏' }
      },
      {
        path: 'data/sources',
        name: 'data-sources',
        component: SourcesView,
        meta: { title: '数据源与采集导入' }
      },
      {
        path: 'data/quality',
        name: 'data-quality',
        component: QualityView,
        meta: { title: '数据质量治理与归并复核' }
      },
      {
        path: 'analysis/postings',
        name: 'analysis-postings',
        component: PostingsView,
        meta: { title: '招聘多维筛选与趋势分析' }
      },
      {
        path: 'analysis/skills',
        name: 'analysis-skills',
        component: SkillsView,
        meta: { title: '岗位技能抽取与标签库' }
      },
      {
        path: 'analysis/forecasts',
        name: 'analysis-forecasts',
        component: ForecastsView,
        meta: { title: '人才需求预测与评估预警' }
      },
      {
        path: 'teaching/programs',
        name: 'teaching-programs',
        component: ProgramsView,
        meta: { title: '专业动态调整建议' }
      },
      {
        path: 'teaching/courses',
        name: 'teaching-courses',
        component: CoursesView,
        meta: { title: 'AI 协同课程体系与内容更新' }
      },
      {
        path: 'teaching/projects',
        name: 'teaching-projects',
        component: ProjectsView,
        meta: { title: '实践项目与工程环节建设' }
      },
      {
        path: 'reports',
        name: 'reports',
        component: ReportsView,
        meta: { title: '分析报告与年度报告导出' }
      },
      {
        path: 'settings/users',
        name: 'settings-users',
        component: UsersView,
        meta: { title: '用户授权、三员互斥与双人复核' }
      },
      {
        path: 'settings/params',
        name: 'settings-params',
        component: ParamsView,
        meta: { title: '系统可配置参数管理' }
      },
      {
        path: 'settings/models',
        name: 'settings-models',
        component: ModelsView,
        meta: { title: 'AI 模型与密钥配置' }
      },
      {
        path: 'settings/audit',
        name: 'settings-audit',
        component: AuditView,
        meta: { title: '安全审计台账与导出' }
      }
    ]
  }
];

export function createAppRouter(history: RouterHistory = createWebHistory()): Router {
  const router = createRouter({
    history,
    routes
  });

  router.beforeEach((to) => {
    const authStore = useAuthStore();
    if (!to.meta.public && !authStore.isAuthenticated) {
      return {
        path: '/login',
        query: { redirect: to.fullPath }
      };
    }
    if (to.path === '/login' && authStore.isAuthenticated) {
      return { path: authStore.defaultRoute };
    }
    return true;
  });

  return router;
}

export const router = createAppRouter();
export default router;
