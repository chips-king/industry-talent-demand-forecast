<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import {
  downloadCourseResource,
  getCourse,
  listCourseSubmissions,
  listCurricula,
  publishCourseRevision,
  reviewCourseSubmission,
  submitCourseUpdate,
  type CourseView,
  type CurriculumView,
  type SubmissionView
} from '@/api/teaching';
import { useAuthStore } from '@/stores/auth';
import { formatStateCode } from '@/utils/labels';
import { formatApiError, triggerBlobDownload } from '@/utils/ui';

const authStore = useAuthStore();

const activeTab = ref<'resources' | 'submissions'>('resources');
const curricula = ref<CurriculumView[]>([]);
const selectedSchemeId = ref('');
const selectedCourse = ref<CourseView | null>(null);
const revisionTargetCourse = ref<CourseView | null>(null);
const submissions = ref<SubmissionView[]>([]);
const loading = ref(false);
const errorText = ref('');
const noticeText = ref('');

const submitDialogVisible = ref(false);
const submitForm = reactive({
  courseId: '',
  previousSubmissionId: '',
  proposalContent: ''
});

const revisionDialogVisible = ref(false);
const revisionForm = reactive({
  summary: '',
  syllabus: '',
  sourceSubmissionId: '',
  expectedCurrentRevisionId: '',
  knowledgeSkillPoints: [] as Array<{ pointName: string; content: string }>,
  keepExistingResources: true,
  newResourceKey: '',
  newResourceFileName: '',
  newResourceContent: ''
});

const overriddenResource = computed(() => {
  const newKey = revisionForm.newResourceKey.trim();
  if (!newKey || !revisionForm.keepExistingResources) return null;
  return (
    revisionTargetCourse.value?.currentRevision?.resources.find(
      (res) => res.resourceKey === newKey
    ) ?? null
  );
});

const showNewResourceDetails = computed(() =>
  Boolean(
    revisionForm.newResourceKey.trim() ||
      revisionForm.newResourceFileName.trim() ||
      revisionForm.newResourceContent.trim()
  )
);

function clearNewResourceFields(): void {
  revisionForm.newResourceKey = '';
  revisionForm.newResourceFileName = '';
  revisionForm.newResourceContent = '';
}

function addKnowledgePoint(): void {
  revisionForm.knowledgeSkillPoints.push({ pointName: '', content: '' });
}

function removeKnowledgePoint(index: number): void {
  revisionForm.knowledgeSkillPoints.splice(index, 1);
}

async function blobToBase64(blob: Blob): Promise<string> {
  const buf = typeof blob.arrayBuffer === 'function'
    ? await blob.arrayBuffer()
    : await new Response(blob).arrayBuffer();
  const bytes = new Uint8Array(buf);
  let binary = '';
  for (let i = 0; i < bytes.length; i += 0x8000) {
    binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  }
  return btoa(binary);
}

async function selectCourse(courseId: string): Promise<void> {
  errorText.value = '';
  try {
    selectedCourse.value = await getCourse(courseId);
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

async function loadAll(): Promise<void> {
  loading.value = true;
  errorText.value = '';
  try {
    const [schemeList, subPage] = await Promise.all([
      listCurricula(),
      listCourseSubmissions({ limit: 50 })
    ]);
    curricula.value = schemeList;
    submissions.value = subPage.items;
    if (schemeList.length > 0) {
      if (!selectedSchemeId.value) {
        selectedSchemeId.value = schemeList[0].schemeId;
      }
      const scheme = schemeList.find((s) => s.schemeId === selectedSchemeId.value) ?? schemeList[0];
      const targetCourseId = selectedCourse.value?.courseId || scheme.courses[0]?.courseId;
      if (targetCourseId) {
        await selectCourse(targetCourseId);
      }
    }
  } catch (err) {
    errorText.value = formatApiError(err);
  } finally {
    loading.value = false;
  }
}

async function handleDownload(resourceKey: string, fileName: string): Promise<void> {
  if (!selectedCourse.value?.currentRevision) return;
  errorText.value = '';
  noticeText.value = '';
  try {
    const blob = await downloadCourseResource(
      selectedCourse.value.courseId,
      selectedCourse.value.currentRevision.revisionId,
      resourceKey
    );
    triggerBlobDownload(blob, fileName);
    noticeText.value = `已下载课程授权资料：${fileName}`;
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

function openResubmitDialog(row: SubmissionView): void {
  errorText.value = '';
  submitForm.courseId = row.courseId;
  submitForm.previousSubmissionId = row.submissionId;
  submitForm.proposalContent = `${row.proposalContent}（按审批退回意见补充）`;
  submitDialogVisible.value = true;
}

function openNewSubmitDialog(): void {
  errorText.value = '';
  submitForm.courseId = selectedCourse.value?.courseId || '';
  submitForm.previousSubmissionId = '';
  submitForm.proposalContent = '';
  submitDialogVisible.value = true;
}

async function submitProposal(): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  try {
    const created = await submitCourseUpdate({
      courseId: submitForm.courseId.trim(),
      previousSubmissionId: submitForm.previousSubmissionId.trim() || undefined,
      proposalContent: submitForm.proposalContent.trim()
    });
    submitDialogVisible.value = false;
    noticeText.value = `课程更新建议已提交（submissionId=${created.submissionId}）`;
    await loadAll();
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

async function handleReviewSubmission(submissionId: string, decision: 'APPROVED' | 'REJECTED'): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  try {
    const res = await reviewCourseSubmission(submissionId, {
      decision,
      reason: decision === 'APPROVED' ? '建议合理，批准纳入后续版本规划' : '需补充实训知识技能点对照'
    });
    noticeText.value = `建议 #${res.submissionId} 审批结论：${formatStateCode(res.reviewStatus)}（当前生效课程版本保持不变，需另行发布版本生效）`;
    await loadAll();
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

async function openRevisionDialog(sourceSubmissionId = '', targetCourseId?: string): Promise<void> {
  errorText.value = '';
  let targetCourse = selectedCourse.value;
  if (targetCourseId && targetCourse?.courseId !== targetCourseId) {
    try {
      targetCourse = await getCourse(targetCourseId);
      selectedCourse.value = targetCourse;
      const matchingScheme = curricula.value.find((s) =>
        s.courses.some((c) => c.courseId === targetCourseId)
      );
      if (matchingScheme) {
        selectedSchemeId.value = matchingScheme.schemeId;
      }
    } catch (err) {
      errorText.value = formatApiError(err);
      return;
    }
  }
  if (!targetCourse) {
    errorText.value = '请先选择目标课程';
    return;
  }
  revisionTargetCourse.value = targetCourse;
  const currentRev = targetCourse.currentRevision;
  revisionForm.summary = '';
  revisionForm.syllabus = currentRev?.syllabus || '';
  revisionForm.sourceSubmissionId = sourceSubmissionId;
  revisionForm.expectedCurrentRevisionId = currentRev?.revisionId || '';
  revisionForm.knowledgeSkillPoints =
    currentRev?.knowledgeSkillPoints.map((kp) => ({
      pointName: kp.pointName,
      content: kp.content
    })) ?? [];
  revisionForm.keepExistingResources = true;
  revisionForm.newResourceKey = '';
  revisionForm.newResourceFileName = '';
  revisionForm.newResourceContent = '';
  revisionDialogVisible.value = true;
}

async function submitRevisionPublish(): Promise<void> {
  const targetCourse = revisionTargetCourse.value;
  if (!targetCourse) return;
  errorText.value = '';
  noticeText.value = '';

  const newKey = revisionForm.newResourceKey.trim();
  const newFile = revisionForm.newResourceFileName.trim();
  const newContent = revisionForm.newResourceContent;
  const hasAnyNewRes = Boolean(newKey || newFile || newContent.trim());
  if (hasAnyNewRes && (!newKey || !newContent.trim())) {
    errorText.value = '追加或替换课程资料时，资料标识与资料正文必须同时填写';
    return;
  }

  try {
    const knowledgeSkillPoints = revisionForm.knowledgeSkillPoints
      .map((kp) => ({
        pointName: kp.pointName.trim(),
        content: kp.content.trim()
      }))
      .filter((kp) => Boolean(kp.pointName));

    const currentRev = targetCourse.currentRevision;
    const resources: Array<{
      resourceKey: string;
      fileName: string;
      contentType?: string;
      base64Content?: string;
      inlineContent?: string;
    }> = [];

    if (revisionForm.keepExistingResources && currentRev && currentRev.resources.length > 0) {
      for (const existing of currentRev.resources) {
        if (newKey && existing.resourceKey === newKey) {
          continue;
        }
        const blob = await downloadCourseResource(
          targetCourse.courseId,
          currentRev.revisionId,
          existing.resourceKey
        );
        resources.push({
          resourceKey: existing.resourceKey,
          fileName: existing.fileName,
          contentType: existing.contentType,
          base64Content: await blobToBase64(blob)
        });
      }
    }

    if (hasAnyNewRes) {
      resources.push({
        resourceKey: newKey,
        fileName: newFile || `${newKey}.txt`,
        contentType: 'text/plain;charset=utf-8',
        inlineContent: newContent
      });
    }

    const rev = await publishCourseRevision(targetCourse.courseId, {
      summary: revisionForm.summary.trim(),
      syllabus: revisionForm.syllabus.trim() || undefined,
      sourceSubmissionId: revisionForm.sourceSubmissionId.trim() || undefined,
      expectedCurrentRevisionId: targetCourse.currentRevision?.revisionId || undefined,
      knowledgeSkillPoints,
      resources
    });
    revisionDialogVisible.value = false;
    noticeText.value = `课程新版本 v${rev.revisionNo} 已生效（revisionId=${rev.revisionId}）`;
    await loadAll();
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

onMounted(() => {
  void loadAll();
});

defineExpose({
  activeTab,
  submitForm,
  revisionForm,
  openResubmitDialog,
  submitProposal,
  handleReviewSubmission,
  submitRevisionPublish
});
</script>

<template>
  <div>
    <el-alert v-if="errorText" data-testid="courses-error" :title="errorText" type="error" show-icon :closable="false" class="mb-16" />
    <el-alert v-if="noticeText" data-testid="courses-notice" :title="noticeText" type="success" show-icon :closable="false" class="mb-16" />

    <el-tabs v-model="activeTab" type="border-card">
      <el-tab-pane label="课程体系、知识技能点与资料下载" name="resources">
        <el-card shadow="never" class="mb-16">
          <div class="toolbar">
            <el-select v-model="selectedSchemeId" size="small" style="width: 300px">
              <el-option
                v-for="s in curricula"
                :key="s.schemeId"
                :label="`${s.programName} · ${s.schemeName} (${s.schemeVersion})`"
                :value="s.schemeId"
              />
            </el-select>
            <el-button
              v-for="c in curricula.find((s) => s.schemeId === selectedSchemeId)?.courses || []"
              :key="c.courseId"
              :type="selectedCourse?.courseId === c.courseId ? 'primary' : 'default'"
              size="small"
              @click="selectCourse(c.courseId)"
            >{{ c.courseCode }} {{ c.courseName }}</el-button>
          </div>
        </el-card>

        <el-card v-if="selectedCourse" shadow="never" data-testid="course-detail-card">
          <template #header>
            <div class="card-header">
              <span>
                {{ selectedCourse.courseName }}
                <el-tag v-if="selectedCourse.currentRevision" type="success" size="small" class="ml-8">
                  当前生效版本 v{{ selectedCourse.currentRevision.revisionNo }}（ID={{ selectedCourse.currentRevision.revisionId }}）
                </el-tag>
              </span>
              <el-button
                v-if="!authStore.session || authStore.hasPermission('course_revision:write')"
                type="primary"
                size="small"
                data-testid="publish-revision-btn"
                @click="openRevisionDialog()"
              >发布新版本生效</el-button>
            </div>
          </template>

          <div v-if="selectedCourse.currentRevision">
            <p class="mb-12"><strong>版本摘要：</strong>{{ selectedCourse.currentRevision.summary }}</p>
            <p class="mb-16"><strong>教学大纲：</strong>{{ selectedCourse.currentRevision.syllabus }}</p>

            <h4 class="sub-title">配套知识技能点</h4>
            <el-table :data="selectedCourse.currentRevision.knowledgeSkillPoints" size="small" stripe class="mb-16">
              <el-table-column prop="pointId" label="ID" width="75" />
              <el-table-column prop="pointName" label="知识技能点" width="220" />
              <el-table-column prop="content" label="能力要求说明" min-width="260" />
            </el-table>

            <h4 class="sub-title">授权课程资料下载</h4>
            <div class="toolbar">
              <el-button
                v-for="res in selectedCourse.currentRevision.resources"
                :key="res.resourceKey"
                size="small"
                type="primary"
                plain
                :data-testid="`download-course-res-${res.resourceKey}`"
                @click="handleDownload(res.resourceKey, res.fileName)"
              >下载 {{ res.fileName }}</el-button>
            </div>
          </div>
        </el-card>
      </el-tab-pane>

      <el-tab-pane label="课程更新提交与审批" name="submissions">
        <el-alert
          title="提示：批准更新建议与课程当前生效版本解耦，审批通过后需由专业负责人发布新版本才会切换当前版本。"
          type="info"
          show-icon
          :closable="false"
          class="mb-16"
        />
        <el-card shadow="never">
          <template #header>
            <div class="card-header">
              <span>课程更新建议与审批记录</span>
              <el-button
                type="primary"
                size="small"
                data-testid="open-submit-proposal-btn"
                :disabled="authStore.session ? !authStore.hasPermission('course_submission:write') : false"
                @click="openNewSubmitDialog"
              >提交更新建议</el-button>
            </div>
          </template>
          <el-table :data="submissions" v-loading="loading" size="small" stripe>
            <el-table-column prop="submissionId" label="单号" width="75" />
            <el-table-column prop="courseName" label="课程名称" width="160" />
            <el-table-column prop="previousSubmissionId" label="关联退回原单" width="110">
              <template #default="{ row }">{{ row.previousSubmissionId || '-' }}</template>
            </el-table-column>
            <el-table-column prop="proposalContent" label="更新建议内容" min-width="230" show-overflow-tooltip />
            <el-table-column label="审批状态" width="105">
              <template #default="{ row }">
                <el-tag
                  :type="row.reviewStatus === 'APPROVED' ? 'success' : row.reviewStatus === 'REJECTED' ? 'danger' : 'warning'"
                  size="small"
                  :title="row.reviewStatus"
                >
                  {{ formatStateCode(row.reviewStatus) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="reason" label="审批意见" min-width="150" show-overflow-tooltip />
            <el-table-column label="操作" width="210">
              <template #default="{ row }">
                <template v-if="row.reviewStatus === 'PENDING'">
                  <el-button link type="success" size="small" :data-testid="`approve-sub-${row.submissionId}`" @click="handleReviewSubmission(row.submissionId, 'APPROVED')">批准</el-button>
                  <el-button link type="danger" size="small" :data-testid="`reject-sub-${row.submissionId}`" @click="handleReviewSubmission(row.submissionId, 'REJECTED')">退回</el-button>
                </template>
                <el-button
                  v-if="row.reviewStatus === 'REJECTED'"
                  link
                  type="primary"
                  size="small"
                  :data-testid="`resubmit-sub-${row.submissionId}`"
                  @click="openResubmitDialog(row)"
                >关联原单重提</el-button>
                <el-button
                  v-if="row.reviewStatus === 'APPROVED'"
                  link
                  type="primary"
                  size="small"
                  :data-testid="`publish-from-sub-${row.submissionId}`"
                  @click="openRevisionDialog(row.submissionId, row.courseId)"
                >按此建议发版</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="submitDialogVisible" title="提交课程更新建议" width="480px">
      <el-alert
        v-if="errorText"
        data-testid="courses-submit-dialog-error"
        :title="errorText"
        type="error"
        show-icon
        :closable="false"
        class="mb-12"
      />
      <el-form label-width="110px" size="small">
        <el-form-item label="课程标识"><el-input v-model="submitForm.courseId" /></el-form-item>
        <el-form-item label="关联退回原单ID"><el-input v-model="submitForm.previousSubmissionId" placeholder="首次提交留空" /></el-form-item>
        <el-form-item label="更新建议内容"><el-input v-model="submitForm.proposalContent" type="textarea" :rows="4" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="submitDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitProposal">提交</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="revisionDialogVisible" title="发布课程新版本生效（含乐观锁）" width="560px">
      <el-alert
        v-if="errorText"
        data-testid="courses-dialog-error"
        :title="errorText"
        type="error"
        show-icon
        :closable="false"
        class="mb-12"
      />
      <el-form label-width="130px" size="small">
        <el-form-item v-if="revisionTargetCourse" label="目标课程">
          <span>{{ revisionTargetCourse.courseCode }} {{ revisionTargetCourse.courseName }} (#{{ revisionTargetCourse.courseId }})</span>
        </el-form-item>
        <el-form-item label="修订摘要"><el-input v-model="revisionForm.summary" /></el-form-item>
        <el-form-item label="新教学大纲"><el-input v-model="revisionForm.syllabus" type="textarea" :rows="3" /></el-form-item>
        <el-form-item label="知识技能点">
          <div style="width: 100%">
            <div
              v-for="(kp, idx) in revisionForm.knowledgeSkillPoints"
              :key="idx"
              class="kp-row"
            >
              <el-input v-model="kp.pointName" placeholder="知识技能点名称" class="mb-6" />
              <el-input v-model="kp.content" type="textarea" :rows="2" placeholder="能力要求说明（支持多行）" class="mb-6" />
              <el-button link type="danger" size="small" @click="removeKnowledgePoint(idx)">删除该条</el-button>
            </div>
            <el-button size="small" plain data-testid="add-kp-btn" @click="addKnowledgePoint">新增知识技能点</el-button>
          </div>
        </el-form-item>
        <el-form-item label="继承原版课程资料">
          <el-checkbox v-model="revisionForm.keepExistingResources">
            保留当前生效版本已登记资料（共 {{ revisionTargetCourse?.currentRevision?.resources.length ?? 0 }} 份）
          </el-checkbox>
        </el-form-item>
        <el-form-item label="追加或替换资料标识">
          <div style="width: 100%">
            <el-input v-model="revisionForm.newResourceKey" placeholder="如 guide-v2（不新增或替换可留空）" />
            <div v-if="overriddenResource" data-testid="override-resource-hint" class="override-hint">
              提示：发布后新版本将覆盖当前版本的同名资料「{{ overriddenResource.fileName }}」（历史版本快照不受影响）。
            </div>
            <el-button
              v-if="showNewResourceDetails"
              link
              type="primary"
              size="small"
              data-testid="clear-course-resource-btn"
              @click="clearNewResourceFields"
            >清空追加资料</el-button>
          </div>
        </el-form-item>
        <el-form-item v-if="showNewResourceDetails" label="追加资料文件名">
          <el-input v-model="revisionForm.newResourceFileName" placeholder="如 实验指导书-v2.txt" />
        </el-form-item>
        <el-form-item v-if="showNewResourceDetails" label="追加资料正文">
          <el-input v-model="revisionForm.newResourceContent" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="关联已批准建议ID"><el-input v-model="revisionForm.sourceSubmissionId" /></el-form-item>
        <el-form-item label="基于生效版本ID">
          <span data-testid="revision-expected-id">{{ revisionTargetCourse?.currentRevision?.revisionId || '首次发版（无基线版本）' }}</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="revisionDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitRevisionPublish">确认发布生效</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-6 { margin-bottom: 6px; }
.mb-12 { margin-bottom: 12px; }
.mb-16 { margin-bottom: 16px; }
.kp-row { padding: 8px; margin-bottom: 8px; border: 1px solid #e5e7eb; border-radius: 6px; background: #f8fafc; }
.override-hint { margin-top: 4px; font-size: 12px; color: #92400e; }
.ml-8 { margin-left: 8px; }
.card-header { display: flex; justify-content: space-between; align-items: center; }
.toolbar { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.sub-title { margin: 0 0 8px; font-size: 14px; color: #1f2937; }
</style>
