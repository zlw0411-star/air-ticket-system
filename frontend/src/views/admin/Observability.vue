<template>
  <div>
    <div style="display:flex; justify-content:space-between; align-items:center; margin-bottom:16px;">
      <h2 style="margin:0; font-size:20px; color:#0f172a;">系统实时可观测性与审计大盘</h2>
      <el-button type="primary" :loading="loading" @click="load">刷新实时指标</el-button>
    </div>

    <div class="stat-grid">
      <div class="stat-card">
        <div class="label">JDK 运行时 & 虚拟线程</div>
        <div class="value" style="font-size:20px;">Java {{ data.javaVersion || '-' }}</div>
        <div class="sub-line">
          <el-tag size="small" :type="data.virtualThreadsEnabled ? 'success' : 'info'">
            Virtual Threads: {{ data.virtualThreadsEnabled ? 'ENABLED' : 'OFF' }}
          </el-tag>
          <el-tag size="small" type="primary" style="margin-left:6px">
            本次请求: {{ data.currentRequestVirtualThread ? '虚拟线程' : '平台线程' }}
          </el-tag>
        </div>
      </div>

      <div class="stat-card">
        <div class="label">两级缓存（Caffeine L1 + Redis L2）</div>
        <div class="value" style="font-size:20px;">{{ data.redisStatus || '-' }}</div>
        <div class="sub-line">{{ data.cacheMode }}</div>
      </div>

      <div class="stat-card">
        <div class="label">消息队列 & AI 熔断器</div>
        <div class="value" style="font-size:20px;">CB: {{ data.circuitBreaker?.state || 'CLOSED' }}</div>
        <div class="sub-line">MQ: {{ data.rabbitMqMode }}</div>
      </div>

      <div class="stat-card">
        <div class="label">JVM 堆内存 / 运行时长</div>
        <div class="value" style="font-size:20px;">{{ data.heapUsedMb || 0 }} / {{ data.heapMaxMb || 0 }} MB</div>
        <div class="sub-line">已稳定运行 {{ data.uptimeSeconds || 0 }} 秒 · AI: {{ data.aiMode }}</div>
      </div>
    </div>

    <el-card style="margin-top: 18px;">
      <div style="display:flex; justify-content:space-between; align-items:center; margin-bottom:12px;">
        <h3 style="margin:0">关键操作审计日志（operation_log）</h3>
        <span style="font-size:12px; color:#64748b;">记录代理代订、协助退改签等高敏操作</span>
      </div>
      <el-table :data="data.auditLogs || []">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="createdAt" label="时间" width="180" />
        <el-table-column prop="userId" label="操作人ID" width="100" />
        <el-table-column prop="action" label="动作类型" width="200">
          <template #default="{ row }">
            <el-tag size="small" type="warning">{{ row.action }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="detail" label="详情" />
      </el-table>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import http from '../../api/http'

const loading = ref(false)
const data = ref<any>({})

async function load() {
  loading.value = true
  try {
    data.value = await http.get('/admin/observability')
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.sub-line { margin-top: 8px; font-size: 12px; color: #64748b; }
</style>
