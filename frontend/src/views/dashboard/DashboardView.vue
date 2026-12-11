<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import * as echarts from 'echarts';
import { getDashboardOverview, type DashboardOverviewView } from '@/api/analytics';
import { listRegions, type RegionView } from '@/api/dataSources';
import { ApiError } from '@/api/types/common';
import { formatEducationCode } from '@/utils/labels';

const regions = ref<RegionView[]>([]);
const overview = ref<DashboardOverviewView | null>(null);
const loading = ref(false);
const errorText = ref('');

const filter = reactive({
  provinceId: '',
  cityId: '',
  dateFrom: '',
  dateTo: ''
});

const regionChartRef = ref<HTMLElement | null>(null);
const trendChartRef = ref<HTMLElement | null>(null);
const eduChartRef = ref<HTMLElement | null>(null);
let regionChart: echarts.ECharts | null = null;
let trendChart: echarts.ECharts | null = null;
let eduChart: echarts.ECharts | null = null;

const provinces = computed(() => regions.value.filter((r) => r.regionLevel === 'PROVINCE'));
const cities = computed(() =>
  regions.value.filter(
    (r) => r.regionLevel === 'CITY' && (!filter.provinceId || r.parentId === filter.provinceId)
  )
);

function formatErr(err: unknown): string {
  if (err instanceof ApiError) {
    return err.requestId ? `${err.message} (requestId: ${err.requestId})` : err.message;
  }
  return err instanceof Error ? err.message : '操作失败';
}

function resizeCharts(): void {
  regionChart?.resize();
  trendChart?.resize();
  eduChart?.resize();
}

function renderCharts(): void {
  if (!overview.value) return;
  if (regionChartRef.value) {
    regionChart = regionChart ?? echarts.init(regionChartRef.value);
    regionChart.setOption({
      grid: { left: 16, right: 16, top: 20, bottom: 24, containLabel: true },
      tooltip: { trigger: 'axis' },
      xAxis: { type: 'category', data: overview.value.regionDistribution.map((r) => r.regionName) },
      yAxis: { type: 'value' },
      series: [{ type: 'bar', data: overview.value.regionDistribution.map((r) => r.postingCount), itemStyle: { color: '#1d4e89' } }]
    });
  }
  if (trendChartRef.value) {
    trendChart = trendChart ?? echarts.init(trendChartRef.value);
    trendChart.setOption({
      grid: { left: 16, right: 16, top: 20, bottom: 24, containLabel: true },
      tooltip: { trigger: 'axis' },
      xAxis: { type: 'category', data: overview.value.monthlyTrends.map((t) => t.month) },
      yAxis: { type: 'value' },
      series: [{ type: 'line', smooth: true, data: overview.value.monthlyTrends.map((t) => t.postingCount), itemStyle: { color: '#0ea5e9' } }]
    });
  }
  if (eduChartRef.value) {
    eduChart = eduChart ?? echarts.init(eduChartRef.value);
    eduChart.setOption({
      tooltip: { trigger: 'item' },
      series: [
        {
          type: 'pie',
          radius: ['38%', '64%'],
          label: { overflow: 'truncate' },
          data: overview.value.educationBreakdown.map((b) => ({
            name: formatEducationCode(b.code),
            value: b.postingCount
          }))
        }
      ]
    });
  }
  requestAnimationFrame(() => resizeCharts());
}

async function loadOverview(): Promise<void> {
  loading.value = true;
  errorText.value = '';
  try {
    overview.value = await getDashboardOverview({
      provinceId: filter.provinceId || undefined,
      cityId: filter.cityId || undefined,
      dateFrom: filter.dateFrom || undefined,
      dateTo: filter.dateTo || undefined
    });
    await nextTick();
    renderCharts();
  } catch (err) {
    errorText.value = formatErr(err);
  } finally {
    loading.value = false;
  }
}

onMounted(async () => {
  window.addEventListener('resize', resizeCharts);
  try {
    regions.value = await listRegions();
  } catch {
    // non-fatal
  }
  await loadOverview();
});

onBeforeUnmount(() => {
  window.removeEventListener('resize', resizeCharts);
  regionChart?.dispose();
  trendChart?.dispose();
  eduChart?.dispose();
});
</script>

<template>
  <div>
    <el-alert v-if="errorText" :title="errorText" type="error" show-icon :closable="false" class="mb-16" />

    <el-card shadow="never" class="mb-16">
      <div class="toolbar">
        <el-select v-model="filter.provinceId" clearable placeholder="省份" size="small" style="width: 140px">
          <el-option v-for="p in provinces" :key="p.regionId" :label="p.regionName" :value="p.regionId" />
        </el-select>
        <el-select v-model="filter.cityId" clearable placeholder="城市" size="small" style="width: 140px">
          <el-option v-for="c in cities" :key="c.regionId" :label="c.regionName" :value="c.regionId" />
        </el-select>
        <el-input v-model="filter.dateFrom" placeholder="开始 YYYY-MM-DD" size="small" style="width: 135px" />
        <el-input v-model="filter.dateTo" placeholder="结束 YYYY-MM-DD" size="small" style="width: 135px" />
        <el-button type="primary" size="small" data-testid="dashboard-refresh-btn" :loading="loading" @click="loadOverview">刷新大屏</el-button>
        <span class="scope-note">{{ overview?.scopeNote }}</span>
      </div>
    </el-card>

    <el-row v-if="overview" :gutter="16" class="mb-16">
      <el-col :span="8"><el-card shadow="never"><div class="kpi-label">长三角有效岗位数</div><div class="kpi-val">{{ overview.totalPostings }}</div></el-card></el-col>
      <el-col :span="8"><el-card shadow="never"><div class="kpi-label">平均最低月薪</div><div class="kpi-val">{{ overview.avgSalaryMin ?? '-' }} 元</div></el-card></el-col>
      <el-col :span="8"><el-card shadow="never"><div class="kpi-label">平均最高月薪</div><div class="kpi-val">{{ overview.avgSalaryMax ?? '-' }} 元</div></el-card></el-col>
    </el-row>

    <el-row :gutter="16" class="mb-16">
      <el-col :span="12">
        <el-card shadow="never">
          <template #header><span>长三角省市分布（苏浙沪皖）</span></template>
          <div ref="regionChartRef" class="chart-box" />
          <div v-if="overview" class="mini-tags">
            <el-tag v-for="r in overview.regionDistribution" :key="r.regionId" size="small" class="mr-4">
              {{ r.regionName }}: {{ r.postingCount }}
            </el-tag>
          </div>
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card shadow="never">
          <template #header><span>月度岗位需求趋势</span></template>
          <div ref="trendChartRef" class="chart-box" />
        </el-card>
      </el-col>
    </el-row>

    <el-row v-if="overview" :gutter="16">
      <el-col :span="8">
        <el-card shadow="never">
          <template #header><span>热门标准岗位 Top 10</span></template>
          <el-table :data="overview.topJobs" size="small">
            <el-table-column prop="jobName" label="标准岗位" />
            <el-table-column prop="postingCount" label="发布数" width="80" />
          </el-table>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card shadow="never">
          <template #header><span>热门技能标签 Top 15</span></template>
          <el-table :data="overview.topSkills" size="small">
            <el-table-column prop="skillName" label="技能" />
            <el-table-column prop="postingCount" label="频次" width="80" />
          </el-table>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card shadow="never">
          <template #header><span>学历结构分布</span></template>
          <div ref="eduChartRef" class="chart-box" />
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<style scoped>
.mb-16 { margin-bottom: 16px; }
.mr-4 { margin-right: 4px; }
.toolbar { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.scope-note { margin-left: auto; font-size: 12px; color: #6b7280; }
.kpi-label { font-size: 12px; color: #6b7280; }
.kpi-val { margin-top: 6px; font-size: 22px; font-weight: 600; color: #0f2942; }
.chart-box { height: 240px; width: 100%; }
.mini-tags { margin-top: 8px; }
</style>
