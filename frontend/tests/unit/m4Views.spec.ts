import { beforeEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount } from '@vue/test-utils';
import ElementPlus from 'element-plus';
import { createPinia, setActivePinia } from 'pinia';
import { routerKey } from 'vue-router';
import ProgramsView from '@/views/teaching/ProgramsView.vue';
import CoursesView from '@/views/teaching/CoursesView.vue';
import ProjectsView from '@/views/teaching/ProjectsView.vue';
import * as teachingApi from '@/api/teaching';

vi.mock('@/api/teaching', () => ({
  listProgramAdjustments: vi.fn(),
  createProgramAdjustment: vi.fn(),
  reviewProgramAdjustment: vi.fn(),
  listCurricula: vi.fn(),
  registerCurriculum: vi.fn(),
  getCourse: vi.fn(),
  publishCourseRevision: vi.fn(),
  downloadCourseResource: vi.fn(),
  listCourseSubmissions: vi.fn(),
  submitCourseUpdate: vi.fn(),
  reviewCourseSubmission: vi.fn(),
  listPracticeProjects: vi.fn(),
  createPracticeProject: vi.fn(),
  downloadPracticeResource: vi.fn()
}));

describe('M4 teaching scenario views contract (AC-06/AC-07/AC-08/AC-09)', () => {
  beforeEach(() => {
    setActivePinia(createPinia());
    vi.clearAllMocks();
  });

  it('ac06ShouldUpdateAnnualTargetBadgeAfterConfirmingAdjustment', async () => {
    vi.mocked(teachingApi.listProgramAdjustments)
      .mockResolvedValueOnce({
        items: [
          {
            adjustmentId: '3',
            programId: '1',
            programCode: '510203',
            programName: '软件技术',
            reportId: '1',
            reviewerId: null,
            deliveryYear: 2026,
            suggestion: '增设AI协同开发课程模块',
            reviewState: 'PENDING',
            reviewedAt: null,
            projectIds: ['1']
          }
        ],
        nextCursor: null,
        total: 1,
        annualSummary: {
          deliveryYear: 2026,
          minRequiredItems: 4,
          confirmedAdjustmentCount: 2,
          confirmedLinkedProjectCount: 1,
          totalConfirmedItems: 3,
          meetsAnnualTarget: false
        }
      })
      .mockResolvedValueOnce({
        items: [
          {
            adjustmentId: '3',
            programId: '1',
            programCode: '510203',
            programName: '软件技术',
            reportId: '1',
            reviewerId: '4',
            deliveryYear: 2026,
            suggestion: '增设AI协同开发课程模块',
            reviewState: 'CONFIRMED',
            reviewedAt: '2026-12-01T12:00:00+08:00',
            projectIds: ['1']
          }
        ],
        nextCursor: null,
        total: 1,
        annualSummary: {
          deliveryYear: 2026,
          minRequiredItems: 4,
          confirmedAdjustmentCount: 3,
          confirmedLinkedProjectCount: 1,
          totalConfirmedItems: 4,
          meetsAnnualTarget: true
        }
      });
    vi.mocked(teachingApi.reviewProgramAdjustment).mockResolvedValue({
      adjustmentId: '3',
      programId: '1',
      programCode: '510203',
      programName: '软件技术',
      reportId: '1',
      reviewerId: '4',
      deliveryYear: 2026,
      suggestion: '增设AI协同开发课程模块',
      reviewState: 'CONFIRMED',
      reviewedAt: '2026-12-01T12:00:00+08:00',
      projectIds: ['1']
    });

    const wrapper = mount(ProgramsView, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    expect(wrapper.get('[data-testid="annual-target-tag"]').text()).toContain('未达年度要求');

    await wrapper.get('[data-testid="confirm-adj-3"]').trigger('click');
    await flushPromises();
    expect(wrapper.get('[data-testid="annual-target-tag"]').text()).toContain('已达年度 ≥4 项要求');
  });

  it('ac07AndAc08ShouldRenderCoursePointsAndPrefillPreviousSubmissionIdOnResubmit', async () => {
    vi.mocked(teachingApi.listCurricula).mockResolvedValue([
      {
        schemeId: '1',
        programId: '1',
        programCode: '510203',
        programName: '软件技术',
        directionName: 'AI协同软件工程',
        schemeName: '人才培养方案',
        schemeVersion: '2026-v1',
        courses: [{ courseId: '1', courseCode: 'SOFT-101', courseName: 'AI协同开发', stateCode: 'ACTIVE', currentRevisionId: '10' }]
      }
    ]);
    vi.mocked(teachingApi.getCourse).mockResolvedValue({
      courseId: '1',
      courseCode: 'SOFT-101',
      courseName: 'AI协同开发',
      stateCode: 'ACTIVE',
      currentRevision: {
        revisionId: '10',
        revisionNo: 1,
        summary: '初始版本',
        syllabus: '教学大纲',
        effectiveAt: '2026-11-20T09:00:00+08:00',
        resources: [{ resourceKey: 'syllabus', fileName: 'syllabus.txt', contentType: 'text/plain' }],
        knowledgeSkillPoints: [{ pointId: '1', pointName: 'Spring Boot 契约设计', content: '掌握OpenAPI设计与单元测试' }]
      }
    });
    vi.mocked(teachingApi.listCourseSubmissions).mockResolvedValue({
      items: [
        {
          submissionId: '81',
          courseId: '1',
          courseCode: 'SOFT-101',
          courseName: 'AI协同开发',
          previousSubmissionId: null,
          submitterId: '5',
          proposalContent: '增加RAG实验',
          submittedAt: '2026-11-28T14:00:00+08:00',
          reviewStatus: 'REJECTED',
          reviewerId: '4',
          reason: '需补充课时',
          reviewedAt: '2026-11-29T09:00:00+08:00'
        }
      ],
      nextCursor: null,
      total: 1
    });

    const wrapper = mount(CoursesView, { global: { plugins: [ElementPlus] } });
    await flushPromises();

    expect(wrapper.text()).toContain('Spring Boot 契约设计');

    const vm = wrapper.vm as unknown as {
      submitForm: { courseId: string; previousSubmissionId: string; proposalContent: string };
      openResubmitDialog: (row: teachingApi.SubmissionView) => void;
    };
    await wrapper.get('[data-testid="resubmit-sub-81"]').trigger('click');
    expect(vm.submitForm.courseId).toBe('1');
    expect(vm.submitForm.previousSubmissionId).toBe('81');
  });

  it('ac09ShouldDisplayStageCoverageGapsAndDownloadAuthorizedResource', async () => {
    vi.mocked(teachingApi.listPracticeProjects).mockResolvedValue({
      items: [
        {
          projectId: '1',
          programId: '1',
          programCode: '510203',
          programName: '软件技术',
          projectName: '长三角招聘数据治理实训',
          caseContent: '完整治理案例',
          referencedSkillIds: ['101'],
          referencedForecastRunId: '101',
          stateCode: 'ACTIVE',
          stageCodes: ['REQUIREMENTS', 'DESIGN', 'IMPLEMENTATION', 'TESTING'],
          resources: [{ resourceId: '1001', resourceName: '任务书.txt', stateCode: 'ACTIVE' }]
        }
      ],
      nextCursor: null,
      total: 1,
      stageCoverage: {
        requiredStages: [
          { stageCode: 'REQUIREMENTS', stageName: '需求分析', covered: true, projectCount: 1 },
          { stageCode: 'DESIGN', stageName: '系统设计', covered: true, projectCount: 1 },
          { stageCode: 'IMPLEMENTATION', stageName: '编码实现', covered: true, projectCount: 1 },
          { stageCode: 'TESTING', stageName: '测试验证', covered: true, projectCount: 1 },
          { stageCode: 'DEPLOYMENT_OPS', stageName: '部署运维', covered: false, projectCount: 0 }
        ],
        coveredStageCount: 4,
        requiredStageCount: 5,
        allStagesCovered: false
      }
    });
    vi.mocked(teachingApi.downloadPracticeResource).mockResolvedValue(new Blob(['guide']));

    const createObjectUrlSpy = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:proj-res');
    const revokeObjectUrlSpy = vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => {});

    const wrapper = mount(ProjectsView, { global: { plugins: [ElementPlus] } });
    await flushPromises();

    expect(wrapper.get('[data-testid="stage-coverage"]').text()).toContain('已覆盖 4 / 5 环节');
    expect(wrapper.get('[data-testid="stage-coverage"]').text()).toContain('缺口（待补）');

    await wrapper.get('[data-testid="download-project-res-1001"]').trigger('click');
    await flushPromises();
    expect(teachingApi.downloadPracticeResource).toHaveBeenCalledWith('1', '1001');

    createObjectUrlSpy.mockRestore();
    revokeObjectUrlSpy.mockRestore();
  });

  it('ac07AndAc08ShouldPreserveKnowledgePointsAndResourcesWhenPublishingRevision', async () => {
    vi.mocked(teachingApi.listCurricula).mockResolvedValue([
      {
        schemeId: '1',
        programId: '1',
        programCode: '510203',
        programName: '软件技术',
        directionName: 'AI协同软件工程',
        schemeName: '人才培养方案',
        schemeVersion: '2026-v1',
        courses: [{ courseId: '1', courseCode: 'SOFT-101', courseName: 'AI协同开发', stateCode: 'ACTIVE', currentRevisionId: '10' }]
      }
    ]);
    vi.mocked(teachingApi.getCourse).mockResolvedValue({
      courseId: '1',
      courseCode: 'SOFT-101',
      courseName: 'AI协同开发',
      stateCode: 'ACTIVE',
      currentRevision: {
        revisionId: '10',
        revisionNo: 1,
        summary: '初始版本',
        syllabus: '教学大纲v1',
        effectiveAt: '2026-11-20T09:00:00+08:00',
        resources: [{ resourceKey: 'syllabus-v1', fileName: 'syllabus-v1.txt', contentType: 'text/plain' }],
        knowledgeSkillPoints: [
          { pointId: '1', pointName: 'Spring Boot 契约设计', content: '掌握OpenAPI设计与单元测试\n支持|符号与多行说明' }
        ]
      }
    });
    vi.mocked(teachingApi.listCourseSubmissions).mockResolvedValue({
      items: [],
      nextCursor: null,
      total: 0
    });
    vi.mocked(teachingApi.downloadCourseResource).mockResolvedValue(new Blob(['hello-course']));
    vi.mocked(teachingApi.publishCourseRevision).mockResolvedValue({
      revisionId: '11',
      revisionNo: 2,
      summary: '新增RAG模块',
      syllabus: '教学大纲v2',
      effectiveAt: '2026-12-02T09:00:00+08:00',
      resources: [{ resourceKey: 'syllabus-v1', fileName: 'syllabus-v1.txt', contentType: 'text/plain' }],
      knowledgeSkillPoints: [
        { pointId: '2', pointName: 'Spring Boot 契约设计', content: '掌握OpenAPI设计与单元测试\n支持|符号与多行说明' }
      ]
    });

    const wrapper = mount(CoursesView, { global: { plugins: [ElementPlus] } });
    await flushPromises();

    await wrapper.get('[data-testid="publish-revision-btn"]').trigger('click');
    const vm = wrapper.vm as unknown as {
      revisionForm: {
        summary: string;
        syllabus: string;
        knowledgeSkillPoints: Array<{ pointName: string; content: string }>;
      };
      submitRevisionPublish: () => Promise<void>;
    };

    expect(vm.revisionForm.knowledgeSkillPoints).toEqual([
      { pointName: 'Spring Boot 契约设计', content: '掌握OpenAPI设计与单元测试\n支持|符号与多行说明' }
    ]);

    vm.revisionForm.summary = '新增RAG模块';
    vm.revisionForm.syllabus = '教学大纲v2';
    await vm.submitRevisionPublish();
    await flushPromises();

    expect(teachingApi.downloadCourseResource).toHaveBeenCalledWith('1', '10', 'syllabus-v1');
    expect(teachingApi.publishCourseRevision).toHaveBeenCalledWith(
      '1',
      expect.objectContaining({
        summary: '新增RAG模块',
        expectedCurrentRevisionId: '10',
        knowledgeSkillPoints: [
          { pointName: 'Spring Boot 契约设计', content: '掌握OpenAPI设计与单元测试\n支持|符号与多行说明' }
        ],
        resources: [
          expect.objectContaining({
            resourceKey: 'syllabus-v1',
            fileName: 'syllabus-v1.txt',
            base64Content: btoa('hello-course')
          })
        ]
      })
    );
  });

  it('ac09ShouldAvoidDemoDefaultsOrPlaceholderResourcesAndDeepLinkEvidenceInProjectsView', async () => {
    vi.mocked(teachingApi.listPracticeProjects).mockResolvedValue({
      items: [
        {
          projectId: '1',
          programId: '2',
          programCode: '510203',
          programName: '软件技术',
          projectName: '真实依据关联项目',
          caseContent: '完整案例',
          referencedSkillIds: ['101'],
          referencedForecastRunId: '205',
          stateCode: 'ACTIVE',
          stageCodes: ['REQUIREMENTS', 'DESIGN'],
          resources: []
        }
      ],
      nextCursor: null,
      total: 1,
      stageCoverage: {
        requiredStages: [
          { stageCode: 'REQUIREMENTS', stageName: '需求分析', covered: true, projectCount: 1 },
          { stageCode: 'DESIGN', stageName: '系统设计', covered: true, projectCount: 1 },
          { stageCode: 'IMPLEMENTATION', stageName: '编码实现', covered: false, projectCount: 0 },
          { stageCode: 'TESTING', stageName: '测试验证', covered: false, projectCount: 0 },
          { stageCode: 'DEPLOYMENT_OPS', stageName: '部署运维', covered: false, projectCount: 0 }
        ],
        coveredStageCount: 2,
        requiredStageCount: 5,
        allStagesCovered: false
      }
    });
    vi.mocked(teachingApi.createPracticeProject).mockResolvedValue({
      projectId: '3',
      programId: '2',
      programCode: '510203',
      programName: '软件技术',
      projectName: '容器化部署实践',
      caseContent: '使用Docker部署与健康检查',
      referencedSkillIds: [],
      referencedForecastRunId: null,
      stateCode: 'ACTIVE',
      stageCodes: ['DEPLOYMENT_OPS'],
      resources: []
    });

    const pushSpy = vi.fn();
    const wrapper = mount(ProjectsView, {
      global: {
        plugins: [ElementPlus],
        provide: { [routerKey as symbol]: { push: pushSpy } }
      }
    });
    await flushPromises();

    const vm = wrapper.vm as unknown as {
      createForm: {
        programId: string;
        projectName: string;
        caseContent: string;
        stageCodes: string[];
        referencedSkillIdsText: string;
        referencedForecastRunId: string;
      };
      submitCreateProject: () => Promise<void>;
    };

    expect(vm.createForm.programId).toBe('');
    expect(vm.createForm.referencedSkillIdsText).toBe('');
    expect(vm.createForm.referencedForecastRunId).toBe('');
    expect(vm.createForm.stageCodes).toEqual(['DEPLOYMENT_OPS']);

    await wrapper.get('[data-testid="jump-skill-1-101"]').trigger('click');
    expect(pushSpy).toHaveBeenCalledWith({ path: '/analysis/skills', query: { skillId: '101' } });
    await wrapper.get('[data-testid="jump-forecast-1"]').trigger('click');
    expect(pushSpy).toHaveBeenCalledWith({ path: '/analysis/forecasts', query: { runId: '205' } });

    vm.createForm.programId = '2';
    vm.createForm.projectName = '容器化部署实践';
    vm.createForm.caseContent = '使用Docker部署与健康检查';
    await vm.submitCreateProject();
    await flushPromises();

    expect(teachingApi.createPracticeProject).toHaveBeenCalledWith(
      expect.objectContaining({
        stageCodes: ['DEPLOYMENT_OPS'],
        resources: undefined
      })
    );
  });

  it('ac08ShouldReplaceSameKeyResourceAndSwitchTargetCourseFromSubmission', async () => {
    vi.mocked(teachingApi.listCurricula).mockResolvedValue([
      {
        schemeId: '1',
        programId: '1',
        programCode: '510203',
        programName: '软件技术',
        directionName: 'AI协同软件工程',
        schemeName: '人才培养方案',
        schemeVersion: '2026-v1',
        courses: [
          { courseId: '1', courseCode: 'SOFT-101', courseName: '课程一', stateCode: 'ACTIVE', currentRevisionId: '10' },
          { courseId: '2', courseCode: 'SOFT-102', courseName: '课程二', stateCode: 'ACTIVE', currentRevisionId: '20' }
        ]
      }
    ]);
    vi.mocked(teachingApi.getCourse).mockImplementation(async (courseId: string) => ({
      courseId,
      courseCode: courseId === '2' ? 'SOFT-102' : 'SOFT-101',
      courseName: courseId === '2' ? '课程二' : '课程一',
      stateCode: 'ACTIVE',
      currentRevision: {
        revisionId: courseId === '2' ? '20' : '10',
        revisionNo: 1,
        summary: `课程${courseId}初始版本`,
        syllabus: `课程${courseId}大纲`,
        effectiveAt: '2026-11-20T09:00:00+08:00',
        resources: [{ resourceKey: 'syllabus-v1', fileName: 'old.txt', contentType: 'text/plain' }],
        knowledgeSkillPoints: [{ pointId: '1', pointName: `课程${courseId}要点`, content: '说明' }]
      }
    }));
    vi.mocked(teachingApi.listCourseSubmissions).mockResolvedValue({
      items: [
        {
          submissionId: '90',
          courseId: '2',
          courseCode: 'SOFT-102',
          courseName: '课程二',
          previousSubmissionId: null,
          submitterId: '5',
          proposalContent: '更新课程二大纲',
          submittedAt: '2026-12-01T10:00:00+08:00',
          reviewStatus: 'APPROVED',
          reviewerId: '4',
          reason: '同意',
          reviewedAt: '2026-12-01T11:00:00+08:00'
        }
      ],
      nextCursor: null,
      total: 1
    });
    vi.mocked(teachingApi.publishCourseRevision).mockResolvedValue({
      revisionId: '21',
      revisionNo: 2,
      summary: '按建议90发版',
      syllabus: '课程2大纲',
      effectiveAt: '2026-12-02T09:50:00+08:00',
      resources: [],
      knowledgeSkillPoints: []
    });

    const wrapper = mount(CoursesView, { global: { plugins: [ElementPlus] } });
    await flushPromises();

    // Currently selected course is '1'; clicking publish on submission '90' (courseId='2') must load course '2'
    await wrapper.get('[data-testid="publish-from-sub-90"]').trigger('click');
    await flushPromises();

    expect(teachingApi.getCourse).toHaveBeenCalledWith('2');

    const vm = wrapper.vm as unknown as {
      revisionForm: {
        summary: string;
        sourceSubmissionId: string;
        expectedCurrentRevisionId: string;
        newResourceKey: string;
        newResourceFileName: string;
        newResourceContent: string;
      };
      submitRevisionPublish: () => Promise<void>;
    };
    expect(vm.revisionForm.sourceSubmissionId).toBe('90');
    expect(vm.revisionForm.expectedCurrentRevisionId).toBe('20');
    expect(wrapper.get('[data-testid="revision-expected-id"]').text()).toBe('20');

    // Even if revisionForm.expectedCurrentRevisionId is cleared, publish still sends the draft's baseline revisionId '20'
    vm.revisionForm.expectedCurrentRevisionId = '';

    // Partial resource input (key without content) must fail fast without calling publish and surface dialog error
    vm.revisionForm.summary = '按建议90发版';
    vm.revisionForm.newResourceKey = 'syllabus-v1';
    vm.revisionForm.newResourceContent = '';
    await flushPromises();
    expect(wrapper.get('[data-testid="override-resource-hint"]').text()).toContain('old.txt');

    await vm.submitRevisionPublish();
    await flushPromises();
    expect(wrapper.get('[data-testid="courses-dialog-error"]').text()).toContain('资料标识与资料正文必须同时填写');
    expect(teachingApi.publishCourseRevision).not.toHaveBeenCalled();

    // Replacing existing key 'syllabus-v1' must NOT download the old file and must only send the new inlineContent
    vm.revisionForm.newResourceFileName = 'new-syllabus.txt';
    vm.revisionForm.newResourceContent = '新版替代内容';
    await vm.submitRevisionPublish();
    await flushPromises();

    expect(teachingApi.downloadCourseResource).not.toHaveBeenCalled();
    expect(teachingApi.publishCourseRevision).toHaveBeenCalledWith(
      '2',
      expect.objectContaining({
        sourceSubmissionId: '90',
        expectedCurrentRevisionId: '20',
        resources: [
          expect.objectContaining({
            resourceKey: 'syllabus-v1',
            fileName: 'new-syllabus.txt',
            inlineContent: '新版替代内容'
          })
        ]
      })
    );
  });

  it('ac09ShouldFailFastWhenProjectResourceNameGivenWithoutContent', async () => {
    vi.mocked(teachingApi.listPracticeProjects).mockResolvedValue({
      items: [],
      nextCursor: null,
      total: 0,
      stageCoverage: {
        requiredStages: [
          { stageCode: 'REQUIREMENTS', stageName: '需求分析', covered: false, projectCount: 0 },
          { stageCode: 'DESIGN', stageName: '系统设计', covered: false, projectCount: 0 },
          { stageCode: 'IMPLEMENTATION', stageName: '编码实现', covered: false, projectCount: 0 },
          { stageCode: 'TESTING', stageName: '测试验证', covered: false, projectCount: 0 },
          { stageCode: 'DEPLOYMENT_OPS', stageName: '部署运维', covered: false, projectCount: 0 }
        ],
        coveredStageCount: 0,
        requiredStageCount: 5,
        allStagesCovered: false
      }
    });

    const wrapper = mount(ProjectsView, { global: { plugins: [ElementPlus] } });
    await flushPromises();

    const vm = wrapper.vm as unknown as {
      createForm: {
        programId: string;
        projectName: string;
        caseContent: string;
        resourceName: string;
        resourceContent: string;
      };
      submitCreateProject: () => Promise<void>;
    };
    vm.createForm.programId = '2';
    vm.createForm.projectName = '测试项目';
    vm.createForm.caseContent = '测试案例';
    vm.createForm.resourceName = '实训手册';
    vm.createForm.resourceContent = '';

    await wrapper.get('[data-testid="open-create-project-btn"]').trigger('click');
    await vm.submitCreateProject();
    await flushPromises();

    expect(wrapper.get('[data-testid="projects-dialog-error"]').text()).toContain('资源名称与资源正文内容必须同时填写');
    expect(teachingApi.createPracticeProject).not.toHaveBeenCalled();
    expect(vm.createForm.resourceName).toBe('实训手册');

    // Clearing resourceName while resourceContent has text must keep detail inputs visible & allow 1-click clear
    vm.createForm.resourceName = '';
    vm.createForm.resourceContent = '残留正文';
    await flushPromises();
    expect(wrapper.find('[data-testid="project-resource-content"]').exists()).toBe(true);

    vi.mocked(teachingApi.createPracticeProject).mockResolvedValue({
      projectId: '9',
      programId: '2',
      programCode: '510203',
      programName: '软件技术',
      projectName: '测试项目',
      caseContent: '测试案例',
      referencedSkillIds: [],
      referencedForecastRunId: null,
      stateCode: 'ACTIVE',
      stageCodes: ['DEPLOYMENT_OPS'],
      resources: []
    });
    await wrapper.get('[data-testid="clear-project-resource-btn"]').trigger('click');
    await flushPromises();
    expect(vm.createForm.resourceContent).toBe('');

    await vm.submitCreateProject();
    await flushPromises();
    expect(teachingApi.createPracticeProject).toHaveBeenCalledWith(
      expect.objectContaining({
        resources: undefined
      })
    );
  });
});
