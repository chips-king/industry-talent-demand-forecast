<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref } from 'vue';
import { routerKey } from 'vue-router';
import {
  createPracticeProject,
  downloadPracticeResource,
  listPracticeProjects,
  type PracticeProjectView,
  type StageCoverageView
} from '@/api/teaching';
import { useAuthStore } from '@/stores/auth';
import { formatStageCode } from '@/utils/labels';
import { formatApiError, triggerBlobDownload } from '@/utils/ui';

const router = inject(routerKey, null);
const authStore = useAuthStore();

const FALLBACK_STAGES = [
  { stageCode: 'REQUIREMENTS', stageName: '需求分析' },
  { stageCode: 'DESIGN', stageName: '系统设计' },
  { stageCode: 'IMPLEMENTATION', stageName: '编码实现' },
  { stageCode: 'TESTING', stageName: '测试验证' },
  { stageCode: 'DEPLOYMENT_OPS', stageName: '部署运维' }
];

const projects = ref<PracticeProjectView[]>([]);
const stageCoverage = ref<StageCoverageView | null>(null);
const stageOptions = computed(() =>
  stageCoverage.value?.requiredStages.length ? stageCoverage.value.requiredStages : FALLBACK_STAGES
);
const loading = ref(false);
const errorText = ref('');
const noticeText = ref('');

const createDialogVisible = ref(false);
const createForm = reactive({
  programId: '',
  projectName: '',
  caseContent: '',
  stageCodes: ['DEPLOYMENT_OPS'] as string[],
  referencedSkillIdsText: '',
  referencedForecastRunId: '',
  resourceName: '',
  resourceFileName: '',
  resourceContent: ''
});

const showResourceDetails = computed(() =>
  Boolean(
    createForm.resourceName.trim() ||
      createForm.resourceFileName.trim() ||
      createForm.resourceContent.trim()
  )
);

function clearResourceFields(): void {
  createForm.resourceName = '';
  createForm.resourceFileName = '';
  createForm.resourceContent = '';
}

function navigateTo(target: string | { path: string; query?: Record<string, string> }): void {
  void router?.push(target);
}

async function loadProjects(): Promise<void> {
  loading.value = true;
  errorText.value = '';
  try {
    const res = await listPracticeProjects({ limit: 50 });
    projects.value = res.items;
    stageCoverage.value = res.stageCoverage;
  } catch (err) {
    errorText.value = formatApiError(err);
  } finally {
    loading.value = false;
  }
}

async function submitCreateProject(): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  const resName = createForm.resourceName.trim();
  const resFile = createForm.resourceFileName.trim();
  const resContent = createForm.resourceContent;
  const hasAnyResourceField = Boolean(resName || resFile || resContent.trim());
  if (hasAnyResourceField && (!resName || !resContent.trim())) {
    errorText.value = '登记配套资源时，资源名称与资源正文内容必须同时填写';
    return;
  }

  try {
    const referencedSkillIds = createForm.referencedSkillIdsText
      .split(/[,，\s]+/)
      .map((s) => s.trim())
      .filter(Boolean);
    await createPracticeProject({
      programId: createForm.programId.trim(),
      projectName: createForm.projectName.trim(),
      caseContent: createForm.caseContent.trim(),
      stageCodes: createForm.stageCodes,
      referencedSkillIds,
      referencedForecastRunId: createForm.referencedForecastRunId.trim() || undefined,
      resources: hasAnyResourceField
        ? [
            {
              resourceName: resName,
              fileName: resFile || `${resName}.txt`,
              contentType: 'text/plain;charset=utf-8',
              inlineContent: resContent
            }
          ]
        : undefined
    });
    createDialogVisible.value = false;
    createForm.projectName = '';
    createForm.caseContent = '';
    createForm.resourceName = '';
    createForm.resourceFileName = '';
    createForm.resourceContent = '';
    noticeText.value = '实践项目已登记，5 环节覆盖统计已刷新';
    await loadProjects();
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

async function handleDownloadResource(projectId: string, resourceId: string, resourceName: string): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  try {
    const blob = await downloadPracticeResource(projectId, resourceId);
    triggerBlobDownload(blob, resourceName);
    noticeText.value = `已下载实践资源：${resourceName}`;
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

onMounted(() => {
  void loadProjects();
});

defineExpose({
  createForm,
  submitCreateProject,
  handleDownloadResource
});
</script>

<template>
  <div>
    <el-alert v-if="errorText" data-testid="projects-error" :title="errorText" type="error" show-icon :closable="false" class="mb-16" />
    <el-alert v-if="noticeText" data-testid="projects-notice" :title="noticeText" type="success" show-icon :closable="false" class="mb-16" />

    <el-card shadow="never" class="mb-16" data-testid="stage-coverage">
      <template #header>
        <div class="card-header">
          <span>软件工程全环节覆盖核查（默认 5 环节）</span>
          <div class="toolbar">
            <el-tag v-if="stageCoverage" :type="stageCoverage.allStagesCovered ? 'success' : 'warning'" size="small">
              已覆盖 {{ stageCoverage.coveredStageCount }} / {{ stageCoverage.requiredStageCount }} 环节
            </el-tag>
            <el-button
              type="primary"
              size="small"
              data-testid="open-create-project-btn"
              :disabled="authStore.session ? !authStore.hasPermission('practice_project:write') : false"
              @click="errorText = ''; createDialogVisible = true"
            >新增实践项目</el-button>
          </div>
        </div>
      </template>

      <div v-if="stageCoverage" class="stage-grid">
        <div v-for="st in stageCoverage.requiredStages" :key="st.stageCode" class="stage-item">
          <div class="stage-name" :title="st.stageCode">{{ st.stageName }}</div>
          <el-tag :type="st.covered ? 'success' : 'danger'" size="small">
            {{ st.covered ? `已覆盖 (${st.projectCount} 项)` : '缺口（待补）' }}
          </el-tag>
        </div>
      </div>
    </el-card>

    <el-card shadow="never">
      <template #header><span>实践项目案例与授权资源</span></template>
      <el-table :data="projects" v-loading="loading" size="small" stripe>
        <el-table-column prop="projectId" label="ID" width="65" />
        <el-table-column prop="projectName" label="项目名称" min-width="180" />
        <el-table-column prop="caseContent" label="案例内容" min-width="220" show-overflow-tooltip />
        <el-table-column label="产业依据" min-width="200">
          <template #default="{ row }">
            <template v-if="row.referencedSkillIds.length > 0">
              <el-button
                v-for="sid in row.referencedSkillIds"
                :key="sid"
                link
                type="primary"
                size="small"
                :data-testid="`jump-skill-${row.projectId}-${sid}`"
                @click="navigateTo({ path: '/analysis/skills', query: { skillId: sid } })"
              >技能 #{{ sid }}</el-button>
            </template>
            <span v-else class="mr-4">-</span>
            <el-button
              v-if="row.referencedForecastRunId"
              link
              type="primary"
              size="small"
              :data-testid="`jump-forecast-${row.projectId}`"
              @click="navigateTo({ path: '/analysis/forecasts', query: { runId: row.referencedForecastRunId } })"
            >预测 #{{ row.referencedForecastRunId }}</el-button>
          </template>
        </el-table-column>
        <el-table-column label="覆盖环节" min-width="190">
          <template #default="{ row }">
            <el-tag v-for="sc in row.stageCodes" :key="sc" size="small" class="mr-4" :title="sc">
              {{ formatStageCode(sc) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="授权资源下载" min-width="190">
          <template #default="{ row }">
            <el-button
              v-for="res in row.resources"
              :key="res.resourceId"
              link
              type="primary"
              size="small"
              :data-testid="`download-project-res-${res.resourceId}`"
              @click="handleDownloadResource(row.projectId, res.resourceId, res.resourceName)"
            >{{ res.resourceName }}</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="createDialogVisible" title="登记软件工程实践项目" width="540px">
      <el-alert
        v-if="errorText"
        data-testid="projects-dialog-error"
        :title="errorText"
        type="error"
        show-icon
        :closable="false"
        class="mb-12"
      />
      <el-form label-width="115px" size="small">
        <el-form-item label="专业标识"><el-input v-model="createForm.programId" placeholder="请输入目标专业 ID" /></el-form-item>
        <el-form-item label="项目名称"><el-input v-model="createForm.projectName" /></el-form-item>
        <el-form-item label="案例内容"><el-input v-model="createForm.caseContent" type="textarea" :rows="3" /></el-form-item>
        <el-form-item label="覆盖工程环节">
          <el-checkbox-group v-model="createForm.stageCodes">
            <el-checkbox
              v-for="st in stageOptions"
              :key="st.stageCode"
              :value="st.stageCode"
            >{{ st.stageName }}</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item label="引用技能ID"><el-input v-model="createForm.referencedSkillIdsText" placeholder="可选：逗号分隔技能标签 ID" /></el-form-item>
        <el-form-item label="引用预测runId"><el-input v-model="createForm.referencedForecastRunId" placeholder="可选：关联预测任务 runId" /></el-form-item>
        <el-form-item label="配套资源名称(可选)">
          <div style="width: 100%">
            <el-input v-model="createForm.resourceName" placeholder="不附带资料可留空" />
            <el-button
              v-if="showResourceDetails"
              link
              type="primary"
              size="small"
              data-testid="clear-project-resource-btn"
              @click="clearResourceFields"
            >清空资料字段</el-button>
          </div>
        </el-form-item>
        <el-form-item v-if="showResourceDetails" label="资源文件名">
          <el-input v-model="createForm.resourceFileName" placeholder="可选，默认同资源名称.txt" />
        </el-form-item>
        <el-form-item v-if="showResourceDetails" label="资源正文内容">
          <el-input
            v-model="createForm.resourceContent"
            data-testid="project-resource-content"
            type="textarea"
            :rows="2"
            placeholder="填写后将一并登记资源"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCreateProject">提交登记</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-12 { margin-bottom: 12px; }
.mb-16 { margin-bottom: 16px; }
.mr-4 { margin-right: 4px; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
.toolbar { display: flex; align-items: center; gap: 8px; }
.stage-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(175px, 1fr)); gap: 12px; }
.stage-item { min-width: 0; padding: 10px 12px; background: #f8fafc; border-radius: 6px; border: 1px solid #e5e7eb; }
.stage-name { font-size: 13px; font-weight: 600; margin-bottom: 6px; color: #1f2937; }
</style>
