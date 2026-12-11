<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import {
  getPostingAnalytics,
  queryPostings,
  type PostingAnalyticsView,
  type PostingView
} from '@/api/analytics';
import { listRegions, type RegionView } from '@/api/dataSources';
import { getPostingSources, type PostingEvidenceView } from '@/api/governance';
import { formatChannel, formatEducationCode, formatExperienceCode, formatStateCode } from '@/utils/labels';
import { formatApiError } from '@/utils/ui';

const regions = ref<RegionView[]>([]);
const postings = ref<PostingView[]>([]);
const analytics = ref<PostingAnalyticsView | null>(null);
const nextCursor = ref<string | null>(null);
const total = ref(0);
const loading = ref(false);
const errorText = ref('');
const provenanceVisible = ref(false);
const provenanceData = ref<PostingEvidenceView | null>(null);

const filter = reactive({
  provinceId: '',
  cityId: '',
  enterpriseId: '',
  standardJobId: '',
  skillId: '',
  dateFrom: '',
  dateTo: ''
});

const provinces = computed(() => regions.value.filter((r) => r.regionLevel === 'PROVINCE'));
const cities = computed(() =>
  regions.value.filter(
    (r) => r.regionLevel === 'CITY' && (!filter.provinceId || r.parentId === filter.provinceId)
  )
);

async function loadData(cursor?: string): Promise<void> {
  loading.value = true;
  errorText.value = '';
  const params = {
    provinceId: filter.provinceId || undefined,
    cityId: filter.cityId || undefined,
    enterpriseId: filter.enterpriseId.trim() || undefined,
    standardJobId: filter.standardJobId.trim() || undefined,
    skillId: filter.skillId.trim() || undefined,
    dateFrom: filter.dateFrom || undefined,
    dateTo: filter.dateTo || undefined
  };
  try {
    const [page, summary] = await Promise.all([
      queryPostings({ ...params, cursor, limit: 20 }),
      getPostingAnalytics(params)
    ]);
    postings.value = page.items;
    nextCursor.value = page.nextCursor;
    total.value = page.total;
    analytics.value = summary;
  } catch (err) {
    errorText.value = formatApiError(err);
  } finally {
    loading.value = false;
  }
}

async function resetFilters(): Promise<void> {
  Object.assign(filter, {
    provinceId: '',
    cityId: '',
    enterpriseId: '',
    standardJobId: '',
    skillId: '',
    dateFrom: '',
    dateTo: ''
  });
  await loadData();
}

async function inspectSources(postingId: string): Promise<void> {
  errorText.value = '';
  try {
    provenanceData.value = await getPostingSources(postingId);
    provenanceVisible.value = true;
  } catch (err) {
    errorText.value = formatApiError(err);
  }
}

onMounted(async () => {
  try {
    regions.value = await listRegions();
  } catch {
    // non-fatal region list load failure surfaced when filtering
  }
  await loadData();
});
</script>

<template>
  <div>
    <el-alert v-if="errorText" data-testid="postings-error" :title="errorText" type="error" show-icon :closable="false" class="mb-16" />

    <el-card shadow="never" class="mb-16">
      <div class="toolbar">
        <el-select v-model="filter.provinceId" clearable placeholder="省份（长三角）" size="small" style="width: 140px">
          <el-option v-for="p in provinces" :key="p.regionId" :label="p.regionName" :value="p.regionId" />
        </el-select>
        <el-select v-model="filter.cityId" clearable placeholder="地市" size="small" style="width: 130px">
          <el-option v-for="c in cities" :key="c.regionId" :label="c.regionName" :value="c.regionId" />
        </el-select>
        <el-input v-model="filter.enterpriseId" data-testid="filter-enterprise" clearable placeholder="企业 ID" size="small" style="width: 115px" />
        <el-input v-model="filter.standardJobId" data-testid="filter-job" clearable placeholder="标准岗位 ID" size="small" style="width: 120px" />
        <el-input v-model="filter.skillId" data-testid="filter-skill" clearable placeholder="技能 ID" size="small" style="width: 110px" />
        <el-input v-model="filter.dateFrom" placeholder="开始 YYYY-MM-DD" size="small" style="width: 130px" />
        <el-input v-model="filter.dateTo" placeholder="结束 YYYY-MM-DD" size="small" style="width: 130px" />
        <el-button type="primary" size="small" data-testid="postings-filter-btn" @click="loadData()">多维筛选</el-button>
        <el-button size="small" data-testid="postings-reset-btn" @click="resetFilters">重置</el-button>
        <span class="scope-note">{{ analytics?.scopeNote }}</span>
      </div>
    </el-card>

    <el-row v-if="analytics" :gutter="16" class="mb-16">
      <el-col :span="8"><el-card shadow="never"><div class="kpi-label">去重岗位发布总数</div><div class="kpi-val">{{ analytics.totalPostings }}</div></el-card></el-col>
      <el-col :span="8"><el-card shadow="never"><div class="kpi-label">平均最低月薪</div><div class="kpi-val">{{ analytics.avgSalaryMin ?? '-' }} 元</div></el-card></el-col>
      <el-col :span="8"><el-card shadow="never"><div class="kpi-label">平均最高月薪</div><div class="kpi-val">{{ analytics.avgSalaryMax ?? '-' }} 元</div></el-card></el-col>
    </el-row>

    <el-alert
      v-if="!loading && !errorText && postings.length === 0"
      data-testid="postings-empty"
      title="当前组合筛选条件下无匹配岗位记录（合法空结果，可放宽省市/企业/岗位/技能/日期范围后重试）"
      type="info"
      show-icon
      :closable="false"
      class="mb-16"
    />

    <el-card shadow="never">
      <template #header><span>招聘明细列表（共 {{ total }} 条）</span></template>
      <el-table :data="postings" v-loading="loading" size="small" stripe>
        <el-table-column prop="postingId" label="ID" width="75" />
        <el-table-column prop="enterpriseName" label="企业名称" min-width="170" show-overflow-tooltip />
        <el-table-column prop="originalJobName" label="岗位名称" min-width="150" show-overflow-tooltip />
        <el-table-column label="长三角城市" width="130">
          <template #default="{ row }">{{ row.regions.join('、') }}</template>
        </el-table-column>
        <el-table-column prop="salaryText" label="薪资文本" width="110" />
        <el-table-column label="学历要求" width="110">
          <template #default="{ row }">
            <span :title="row.educationCode || ''">{{ formatEducationCode(row.educationCode) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="经验要求" width="105">
          <template #default="{ row }">
            <span :title="row.experienceCode || ''">{{ formatExperienceCode(row.experienceCode) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="publishedDate" label="发布日期" width="110" />
        <el-table-column label="溯源" width="90">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="inspectSources(row.postingId)">查看出处</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="nextCursor" class="pager">
        <el-button size="small" @click="loadData(nextCursor ?? undefined)">下一页</el-button>
      </div>
    </el-card>

    <el-dialog v-model="provenanceVisible" title="招聘数据来源溯源" width="680px">
      <div v-if="provenanceData">
        <p class="mb-16">
          岗位：<strong>{{ provenanceData.originalJobName }}</strong>（状态：<span :title="provenanceData.recordState">{{ formatStateCode(provenanceData.recordState) }}</span>）
        </p>
        <el-table :data="provenanceData.sources" size="small" stripe>
          <el-table-column prop="sourceName" label="数据源" min-width="140" />
          <el-table-column label="渠道" width="100">
            <template #default="{ row }">
              <span :title="row.channel">{{ formatChannel(row.channel) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="originRef" label="出处标识" min-width="160" show-overflow-tooltip />
          <el-table-column prop="collectedAt" label="采集时间" width="170" />
        </el-table>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.mb-16 { margin-bottom: 16px; }
.toolbar { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.scope-note { margin-left: auto; font-size: 12px; color: #6b7280; }
.kpi-label { font-size: 12px; color: #6b7280; }
.kpi-val { margin-top: 6px; font-size: 22px; font-weight: 600; color: #0f2942; }
.pager { margin-top: 12px; text-align: right; }
</style>
