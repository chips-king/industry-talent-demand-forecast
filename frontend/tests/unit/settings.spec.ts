import { beforeEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount } from '@vue/test-utils';
import ElementPlus from 'element-plus';
import { createPinia, setActivePinia } from 'pinia';
import UsersView from '@/views/settings/UsersView.vue';
import ParamsView from '@/views/settings/ParamsView.vue';
import AuditView from '@/views/settings/AuditView.vue';
import { ApiError } from '@/api/types/common';
import * as usersApi from '@/api/users';

vi.mock('@/api/users', () => ({
  isCriticalOperation: vi.fn((data: unknown) =>
    typeof data === 'object' && data !== null && 'operationId' in data
  ),
  listUsers: vi.fn(),
  createUser: vi.fn(),
  updateUser: vi.fn(),
  assignUserRoles: vi.fn(),
  listRoles: vi.fn(),
  updateRoleAccessPolicy: vi.fn(),
  listSystemConfigs: vi.fn(),
  updateSystemConfig: vi.fn(),
  queryAuditEvents: vi.fn(),
  exportAuditEvents: vi.fn(),
  listCriticalOperations: vi.fn(),
  reviewCriticalOperation: vi.fn()
}));

describe('Settings views contract (AC-11)', () => {
  beforeEach(() => {
    setActivePinia(createPinia());
    vi.clearAllMocks();
  });

  it('ac11ShouldUpdateSystemConfigInParamsView', async () => {
    vi.mocked(usersApi.listSystemConfigs).mockResolvedValue([
      {
        configKey: 'forecast.min_periods',
        configValue: '3',
        description: '预测训练最小有效观测月数',
        updatedBy: '1',
        updatedAt: '2026-12-01T10:00:00+08:00'
      }
    ]);
    vi.mocked(usersApi.updateSystemConfig).mockResolvedValue({
      configKey: 'forecast.min_periods',
      configValue: '4',
      description: '调整最小有效观测月为 4',
      updatedBy: '1',
      updatedAt: '2026-12-01T13:00:00+08:00'
    });

    const wrapper = mount(ParamsView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    expect(wrapper.text()).toContain('forecast.min_periods');

    const vm = wrapper.vm as unknown as {
      openEditDialog: (row: usersApi.SystemConfigView) => void;
      editForm: { configKey: string; configValue: string; description: string };
      submitEdit: () => Promise<void>;
    };
    vm.openEditDialog({
      configKey: 'forecast.min_periods',
      configValue: '3',
      description: '预测训练最小有效观测月数',
      updatedBy: '1',
      updatedAt: '2026-12-01T10:00:00+08:00'
    });
    vm.editForm.configValue = '4';
    vm.editForm.description = '调整最小有效观测月为 4';
    await vm.submitEdit();
    await flushPromises();

    expect(usersApi.updateSystemConfig).toHaveBeenCalledWith('forecast.min_periods', {
      configValue: '4',
      description: '调整最小有效观测月为 4'
    });
  });

  it('ac11ShouldFilterAndExportAuditEventsInAuditView', async () => {
    vi.mocked(usersApi.queryAuditEvents).mockResolvedValue({
      items: [
        {
          eventId: '5001',
          actorId: '1',
          eventType: 'USER_LOGIN_SUCCESS',
          targetRef: 'user:1',
          resultCode: 'SUCCESS',
          occurredAt: '2026-12-01T12:00:00+08:00',
          detail: '登录成功',
          sourceService: 'user-service',
          sourceEventId: null
        }
      ],
      nextCursor: null,
      total: 1
    });
    vi.mocked(usersApi.exportAuditEvents).mockResolvedValue(new Blob(['eventId,eventType\n5001,USER_LOGIN_SUCCESS']));

    const createObjectUrlSpy = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:mock-csv');
    const revokeObjectUrlSpy = vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => {});

    const wrapper = mount(AuditView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    expect(wrapper.text()).toContain('USER_LOGIN_SUCCESS');
    await wrapper.get('[data-testid="audit-export-btn"]').trigger('click');
    await flushPromises();

    expect(usersApi.exportAuditEvents).toHaveBeenCalledTimes(1);
    createObjectUrlSpy.mockRestore();
    revokeObjectUrlSpy.mockRestore();
  });

  it('ac11ShouldSurfaceSeparationErrorAndPendingReviewInUsersView', async () => {
    vi.mocked(usersApi.listUsers).mockResolvedValue({
      items: [
        {
          userId: '10',
          accountKey: 'secadmin01',
          displayName: '安全管理员',
          stateCode: 'ACTIVE',
          credentialVersion: 1,
          roleCodes: ['SEC_ADMIN']
        }
      ],
      nextCursor: null,
      total: 1
    });
    vi.mocked(usersApi.listRoles).mockResolvedValue([
      {
        roleId: '1',
        roleCode: 'SYS_ADMIN',
        roleName: '系统管理员',
        permissionCodes: ['user:create'],
        dataScopes: []
      },
      {
        roleId: '2',
        roleCode: 'SEC_ADMIN',
        roleName: '安全管理员',
        permissionCodes: ['role:assign'],
        dataScopes: []
      }
    ]);
    vi.mocked(usersApi.listCriticalOperations).mockResolvedValue({
      items: [
        {
          operationId: '701',
          operationType: 'USER_DISABLE',
          targetType: 'USER',
          targetId: '10',
          stateCode: 'PENDING',
          requiredReviewers: 1,
          approvedReviewers: 0,
          initiatorId: '1',
          createdAt: '2026-12-01T10:00:00+08:00',
          resolvedAt: null
        }
      ],
      nextCursor: null,
      total: 1
    });
    vi.mocked(usersApi.reviewCriticalOperation).mockRejectedValue(
      new ApiError({
        status: 403,
        errorCode: 'SELF_REVIEW_FORBIDDEN',
        message: '禁止自审：发起人不能复核本人发起的关键操作',
        requestId: 'req-self-review-403'
      })
    );
    vi.mocked(usersApi.assignUserRoles).mockRejectedValue(
      new ApiError({
        status: 409,
        errorCode: 'SEPARATION_OF_DUTIES_VIOLATION',
        message: 'SYS_ADMIN 与 SEC_ADMIN 互斥，禁止同时授予',
        requestId: 'req-sod-409'
      })
    );

    const wrapper = mount(UsersView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    expect(wrapper.get('[data-testid="critical-ops-card"]').text()).toContain('USER_DISABLE');

    const vm = wrapper.vm as unknown as {
      roleDialog: { userId: string; roleIds: string[] };
      submitRoleAssignment: () => Promise<void>;
      submitCriticalReview: (id: string, decision: 'APPROVED' | 'REJECTED') => Promise<void>;
    };
    vm.roleDialog.userId = '10';
    vm.roleDialog.roleIds = ['1', '2'];
    await vm.submitRoleAssignment();
    await flushPromises();

    expect(wrapper.get('[data-testid="users-error"]').text()).toContain('SYS_ADMIN 与 SEC_ADMIN 互斥');

    await vm.submitCriticalReview('701', 'APPROVED');
    await flushPromises();

    expect(wrapper.get('[data-testid="users-error"]').text()).toContain('禁止自审');
  });

  it('ac11ShouldAllowSystemAdminWithoutRoleReadToLoadUsersAndCriticalOps', async () => {
    vi.mocked(usersApi.listUsers).mockResolvedValue({
      items: [
        {
          userId: '1',
          accountKey: 'sysadmin01',
          displayName: '系统管理员',
          stateCode: 'ACTIVE',
          credentialVersion: 1,
          roleCodes: ['SYSTEM_ADMIN']
        }
      ],
      nextCursor: null,
      total: 1
    });
    vi.mocked(usersApi.listRoles).mockRejectedValue(
      new ApiError({
        status: 403,
        errorCode: 'FORBIDDEN',
        message: '无 role:read 权限',
        requestId: 'req-role-403'
      })
    );
    vi.mocked(usersApi.listCriticalOperations).mockResolvedValue({
      items: [
        {
          operationId: '702',
          operationType: 'ACCESS_POLICY_UPDATE',
          targetType: 'ROLE',
          targetId: '4',
          stateCode: 'PENDING',
          requiredReviewers: 1,
          approvedReviewers: 0,
          initiatorId: '2',
          createdAt: '2026-12-01T11:00:00+08:00',
          resolvedAt: null
        }
      ],
      nextCursor: null,
      total: 1
    });

    const wrapper = mount(UsersView, {
      global: { plugins: [ElementPlus] }
    });
    await flushPromises();

    expect(wrapper.find('[data-testid="users-error"]').exists()).toBe(false);
    expect(wrapper.text()).toContain('sysadmin01');
    expect(wrapper.get('[data-testid="roles-access-denied"]').text()).toContain('role:read');
    expect(wrapper.get('[data-testid="critical-ops-card"]').text()).toContain('ACCESS_POLICY_UPDATE');
  });
});
