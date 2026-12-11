<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import {
  assignUserRoles,
  createUser,
  isCriticalOperation,
  listCriticalOperations,
  listRoles,
  listUsers,
  reviewCriticalOperation,
  updateRoleAccessPolicy,
  updateUser,
  type CriticalOperationView,
  type MutationResult,
  type RoleAccessView,
  type UserView
} from '@/api/users';
import { ApiError } from '@/api/types/common';
import { useAuthStore } from '@/stores/auth';
import {
  formatCriticalOperationType,
  formatPermissionList,
  formatRoleCode,
  formatStateCode,
  formatTargetType
} from '@/utils/labels';
import { formatApiError } from '@/utils/ui';

const authStore = useAuthStore();

const users = ref<UserView[]>([]);
const roles = ref<RoleAccessView[]>([]);
const criticalOperations = ref<CriticalOperationView[]>([]);
const usersAccessDenied = ref(false);
const rolesAccessDenied = ref(false);
const loading = ref(false);
const errorText = ref('');
const noticeText = ref('');

const createDialogVisible = ref(false);
const createForm = reactive({
  accountKey: '',
  displayName: '',
  password: '',
  roleIds: [] as string[]
});

const roleDialogVisible = ref(false);
const roleDialog = reactive({
  userId: '',
  accountKey: '',
  roleIds: [] as string[]
});

const policyDialogVisible = ref(false);
const policyForm = reactive({
  roleId: '',
  roleName: '',
  permissionsText: ''
});

async function loadData(): Promise<void> {
  loading.value = true;
  errorText.value = '';
  usersAccessDenied.value = false;
  rolesAccessDenied.value = false;
  try {
    const [userPage, roleList, opPage] = await Promise.all([
      listUsers({ limit: 50 }).catch((err: unknown) => {
        if (err instanceof ApiError && err.status === 403) {
          usersAccessDenied.value = true;
          return { items: [] as UserView[], nextCursor: null, total: 0 };
        }
        throw err;
      }),
      !authStore.session || authStore.hasPermission('role:read')
        ? listRoles().catch((err: unknown) => {
            if (err instanceof ApiError && err.status === 403) {
              rolesAccessDenied.value = true;
              return [] as RoleAccessView[];
            }
            throw err;
          })
        : (() => {
            rolesAccessDenied.value = true;
            return Promise.resolve([] as RoleAccessView[]);
          })(),
      listCriticalOperations({ limit: 50 }).catch((err: unknown) => {
        if (err instanceof ApiError && err.status === 403) {
          return { items: [] as CriticalOperationView[], nextCursor: null, total: 0 };
        }
        throw err;
      })
    ]);
    users.value = userPage.items;
    roles.value = roleList;
    criticalOperations.value = opPage.items;
  } catch (err) {
    errorText.value = formatApiError(err);
  } finally {
    loading.value = false;
  }
}

async function handleMutationResult<T>(
  res: MutationResult<T>,
  queuedPrefix: string,
  doneMessage: string
): Promise<void> {
  if (res.status === 202 || isCriticalOperation(res.data)) {
    noticeText.value = `${queuedPrefix}已进入双人复核队列（operationId: ${(res.data as CriticalOperationView).operationId}）`;
  } else {
    noticeText.value = doneMessage;
  }
  await loadData();
}

async function submitCreateUser(): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  try {
    await createUser({ ...createForm });
    createDialogVisible.value = false;
    Object.assign(createForm, { accountKey: '', displayName: '', password: '', roleIds: [] });
    noticeText.value = '账号已创建';
    await loadData();
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

async function toggleUserState(user: UserView): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  const targetState = user.stateCode === 'ACTIVE' ? 'DISABLED' : 'ACTIVE';
  try {
    const res = await updateUser(user.userId, { stateCode: targetState });
    await handleMutationResult(
      res,
      '关键操作',
      `用户 ${user.accountKey} 状态已更新为${formatStateCode(targetState)}`
    );
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

function openRoleDialog(user: UserView): void {
  roleDialog.userId = user.userId;
  roleDialog.accountKey = user.accountKey;
  roleDialog.roleIds = roles.value
    .filter((r) => user.roleCodes.includes(r.roleCode))
    .map((r) => r.roleId);
  roleDialogVisible.value = true;
}

async function submitRoleAssignment(): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  try {
    const res = await assignUserRoles(roleDialog.userId, roleDialog.roleIds);
    roleDialogVisible.value = false;
    await handleMutationResult(res, '角色变更', '用户角色已更新');
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

function openPolicyDialog(role: RoleAccessView): void {
  policyForm.roleId = role.roleId;
  policyForm.roleName = role.roleName;
  policyForm.permissionsText = role.permissionCodes.join(', ');
  policyDialogVisible.value = true;
}

async function submitPolicy(): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  try {
    const permissions = policyForm.permissionsText
      .split(/[,，\n]/)
      .map((s) => s.trim())
      .filter(Boolean);
    const res = await updateRoleAccessPolicy(policyForm.roleId, { permissionCodes: permissions });
    policyDialogVisible.value = false;
    await handleMutationResult(res, '权限策略变更', '角色访问策略已更新');
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

async function submitCriticalReview(
  operationId: string,
  decision: 'APPROVED' | 'REJECTED',
  reason?: string
): Promise<void> {
  errorText.value = '';
  noticeText.value = '';
  try {
    const updated = await reviewCriticalOperation(operationId, {
      decision,
      reason: reason || (decision === 'APPROVED' ? '独立复核通过' : '复核驳回')
    });
    noticeText.value = `关键操作 ${updated.operationId} 复核状态：${formatStateCode(updated.stateCode)}`;
    await loadData();
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

onMounted(() => {
  void loadData();
});

defineExpose({
  roleDialog,
  submitRoleAssignment,
  submitCriticalReview
});
</script>

<template>
  <div>
    <el-alert
      v-if="errorText"
      data-testid="users-error"
      :title="errorText"
      type="error"
      show-icon
      :closable="false"
      class="mb-16"
    />
    <el-alert
      v-if="noticeText"
      data-testid="users-notice"
      :title="noticeText"
      type="success"
      show-icon
      :closable="false"
      class="mb-16"
    />

    <el-card shadow="never" class="mb-16">
      <template #header>
        <div class="card-header">
          <span>账号与三员分立授权管理</span>
          <el-button type="primary" size="small" data-testid="open-create-user-btn" @click="createDialogVisible = true">新增账号</el-button>
        </div>
      </template>
      <el-table :data="users" v-loading="loading" size="small" stripe>
        <el-table-column prop="userId" label="ID" width="70" />
        <el-table-column prop="accountKey" label="账号" width="140" />
        <el-table-column prop="displayName" label="姓名" width="140" />
        <el-table-column label="角色">
          <template #default="{ row }">
            <el-tag v-for="rc in row.roleCodes" :key="rc" size="small" class="mr-4" :title="rc">
              {{ formatRoleCode(rc) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.stateCode === 'ACTIVE' ? 'success' : 'info'" size="small" :title="row.stateCode">
              {{ formatStateCode(row.stateCode) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="190">
          <template #default="{ row }">
            <el-button v-if="!rolesAccessDenied" link type="primary" size="small" @click="openRoleDialog(row)">分配角色</el-button>
            <el-button link type="warning" size="small" @click="toggleUserState(row)">
              {{ row.stateCode === 'ACTIVE' ? '停用' : '启用' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never" class="mb-16">
      <template #header>
        <span>角色权限与数据范围策略</span>
      </template>
      <el-alert
        v-if="rolesAccessDenied"
        data-testid="roles-access-denied"
        title="按三员分立规则，当前账号无角色查看权限；角色列表与访问策略由安全管理员维护。"
        type="info"
        show-icon
        :closable="false"
      />
      <el-table v-else :data="roles" v-loading="loading" size="small" stripe>
        <el-table-column prop="roleName" label="角色名称" width="160">
          <template #default="{ row }">
            <span :title="row.roleCode">{{ row.roleName || formatRoleCode(row.roleCode) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="授权权限">
          <template #default="{ row }">
            <span :title="row.permissionCodes.join(', ')">{{ formatPermissionList(row.permissionCodes) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openPolicyDialog(row)">调整策略</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never" data-testid="critical-ops-card">
      <template #header>
        <div class="card-header">
          <span>关键操作双人复核队列（禁止自审，需独立有权人复核后生效）</span>
          <el-button size="small" @click="loadData">刷新队列</el-button>
        </div>
      </template>
      <el-table :data="criticalOperations" v-loading="loading" size="small" stripe>
        <el-table-column prop="operationId" label="操作ID" width="90" />
        <el-table-column label="关键操作类型" width="180">
          <template #default="{ row }">
            <span :title="row.operationType">{{ formatCriticalOperationType(row.operationType) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="目标对象" width="150">
          <template #default="{ row }">
            <span :title="`${row.targetType}:${row.targetId}`">{{ formatTargetType(row.targetType) }} #{{ row.targetId }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="initiatorId" label="发起人ID" width="95" />
        <el-table-column label="复核进度" width="100">
          <template #default="{ row }">{{ row.approvedReviewers }} / {{ row.requiredReviewers }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.stateCode === 'EXECUTED' ? 'success' : row.stateCode === 'REJECTED' ? 'danger' : 'warning'" size="small" :title="row.stateCode">
              {{ formatStateCode(row.stateCode) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="发起时间" min-width="160" />
        <el-table-column label="复核结论" width="150">
          <template #default="{ row }">
            <template v-if="row.stateCode === 'PENDING'">
              <el-button
                link
                type="success"
                size="small"
                :data-testid="`critical-approve-${row.operationId}`"
                @click="submitCriticalReview(row.operationId, 'APPROVED')"
              >同意复核</el-button>
              <el-button
                link
                type="danger"
                size="small"
                :data-testid="`critical-reject-${row.operationId}`"
                @click="submitCriticalReview(row.operationId, 'REJECTED')"
              >驳回</el-button>
            </template>
            <span v-else>{{ row.resolvedAt || '已办结' }}</span>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="createDialogVisible" title="新增校内账号" width="440px">
      <el-form label-width="85px" size="small">
        <el-form-item label="账号标识"><el-input v-model="createForm.accountKey" /></el-form-item>
        <el-form-item label="显示名称"><el-input v-model="createForm.displayName" /></el-form-item>
        <el-form-item label="初始密码"><el-input v-model="createForm.password" type="password" /></el-form-item>
        <el-form-item v-if="!rolesAccessDenied" label="授予角色">
          <el-select v-model="createForm.roleIds" multiple style="width: 100%">
            <el-option v-for="r in roles" :key="r.roleId" :label="r.roleName" :value="r.roleId" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCreateUser">创建</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="roleDialogVisible" :title="`分配角色：${roleDialog.accountKey}`" width="420px">
      <el-select v-model="roleDialog.roleIds" multiple style="width: 100%">
        <el-option v-for="r in roles" :key="r.roleId" :label="r.roleName" :value="r.roleId" />
      </el-select>
      <template #footer>
        <el-button @click="roleDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitRoleAssignment">提交</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="policyDialogVisible" :title="`调整策略：${policyForm.roleName}`" width="520px">
      <el-input v-model="policyForm.permissionsText" type="textarea" :rows="4" placeholder="逗号分隔权限编码" />
      <template #footer>
        <el-button @click="policyDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitPolicy">保存策略</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-16 {
  margin-bottom: 16px;
}

.mr-4 {
  margin-right: 4px;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
</style>
