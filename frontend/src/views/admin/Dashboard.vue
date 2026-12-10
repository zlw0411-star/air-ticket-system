<template>
  <div>
    <div class="stat-grid">
      <div class="stat-card"><div class="label">累计订单</div><div class="value">{{ stats.orderCount || 0 }}</div></div>
      <div class="stat-card"><div class="label">累计营收</div><div class="value">¥{{ stats.revenue || 0 }}</div></div>
      <div class="stat-card"><div class="label">今日订单</div><div class="value">{{ stats.todayOrderCount || 0 }}</div></div>
      <div class="stat-card"><div class="label">今日营收</div><div class="value">¥{{ stats.todayRevenue || 0 }}</div></div>
    </div>

    <el-card style="margin-top:16px">
      <div style="display:flex; justify-content:space-between; align-items:center; margin-bottom:12px;">
        <h3 style="margin:0">按日营收趋势</h3>
        <div style="display:flex; gap:8px;">
          <el-date-picker v-model="dateRange" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" />
          <el-button type="primary" @click="load">筛选</el-button>
        </div>
      </div>
      <TrendChart :points="stats.dailyTrend || []" />
    </el-card>

    <el-card style="margin-top:16px">
      <h3>热门航线</h3>
      <el-table :data="stats.hotRoutes || []">
        <el-table-column prop="flightNo" label="航班号" />
        <el-table-column prop="route" label="航线" />
        <el-table-column prop="count" label="出票数" />
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import http from '../../api/http'
import TrendChart from '../../components/TrendChart.vue'

const stats = ref({})
const dateRange = ref([])

async function load() {
  const params = {}
  if (dateRange.value && dateRange.value.length === 2) {
    params.startDate = dateRange.value[0]
    params.endDate = dateRange.value[1]
  }
  stats.value = await http.get('/admin/statistics', { params })
}

onMounted(load)
</script>
