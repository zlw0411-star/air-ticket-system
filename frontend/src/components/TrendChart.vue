<template>
  <div class="trend-box">
    <div v-if="!points.length" class="empty">暂无趋势数据</div>
    <svg v-else :viewBox="`0 0 ${width} ${height}`" class="chart-svg" role="img" aria-label="营收趋势图">
      <line :x1="pad" :y1="height - pad" :x2="width - pad" :y2="height - pad" stroke="#e5e7eb" />
      <line :x1="pad" :y1="pad" :x2="pad" :y2="height - pad" stroke="#e5e7eb" />
      <polyline fill="none" stroke="#1a56db" stroke-width="2.5" :points="polylinePoints" />
      <g v-for="(pt, idx) in coords" :key="pt.date">
        <circle :cx="pt.x" :cy="pt.y" r="4" fill="#1a56db">
          <title>{{ pt.date }}：¥{{ pt.revenue }}（{{ pt.orderCount }}单）</title>
        </circle>
        <text :x="pt.x" :y="height - 8" text-anchor="middle" font-size="11" fill="#6b7280">
          {{ pt.date.slice(5) }}
        </text>
        <text v-if="pt.revenue > 0 || idx === coords.length - 1" :x="pt.x" :y="pt.y - 8" text-anchor="middle" font-size="10" fill="#1f2937">
          ¥{{ pt.revenue }}
        </text>
      </g>
    </svg>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { DailyTrendPoint } from '../api/types'

const props = defineProps<{ points: DailyTrendPoint[] }>()

const width = 680
const height = 220
const pad = 34

const coords = computed(() => {
  const list = props.points || []
  const maxVal = Math.max(100, ...list.map((p) => Number(p.revenue) || 0))
  const stepX = list.length > 1 ? (width - pad * 2) / (list.length - 1) : 0
  return list.map((p, i) => {
    const rev = Number(p.revenue) || 0
    const x = list.length === 1 ? width / 2 : pad + i * stepX
    const y = height - pad - (rev / maxVal) * (height - pad * 2)
    return { ...p, revenue: rev, x, y }
  })
})

const polylinePoints = computed(() => coords.value.map((c) => `${c.x},${c.y}`).join(' '))
</script>

<style scoped>
.trend-box { width: 100%; overflow-x: auto; }
.chart-svg { width: 100%; max-height: 240px; display: block; }
.empty { color: #9ca3af; text-align: center; padding: 32px 0; }
</style>
