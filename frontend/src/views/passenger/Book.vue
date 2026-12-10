<template>
  <div class="page-wrap" v-if="flight">
    <div class="book-grid">
      <el-card>
        <h3>填写乘机人信息</h3>
        <p class="flight-banner">
          <strong>{{ flight.airline }} {{ flight.flightNo }}</strong>
          <span>{{ flight.departureCity }} ✈ {{ flight.arrivalCity }}</span>
          <span class="time">{{ flight.departureTime }}</span>
        </p>

        <el-alert
          v-if="auth.isAgent"
          type="info"
          :closable="false"
          style="margin: 12px 0"
          title="值机代理 / 管理员代客订票模式（可指定归属乘客与会员折扣）"
        >
          <template #default>
            <div style="display: flex; gap: 10px; margin-top: 8px; flex-wrap: wrap;">
              <el-select v-model="targetUserId" placeholder="默认本人，或选择代订乘客" clearable filterable style="width: 220px">
                <el-option v-for="u in passengerUsers" :key="u.id" :label="`${u.realName} (${u.username})`" :value="u.id" />
              </el-select>
              <el-select v-model="vipCode" placeholder="按乘客默认等级，或指定折扣" clearable style="width: 220px">
                <el-option v-for="v in vipLevels" :key="v.code" :label="`${v.name} (${Math.round(v.discountRate * 100)}%)`" :value="v.code" />
              </el-select>
            </div>
          </template>
        </el-alert>

        <el-radio-group v-model="cabinType" style="margin:12px 0" @change="selectedSeats = []">
          <el-radio-button value="ECONOMY">经济舱 ¥{{ flight.economyPrice }}（余{{ flight.economyAvailable }}）</el-radio-button>
          <el-radio-button value="BUSINESS">商务舱 ¥{{ flight.businessPrice }}（余{{ flight.businessAvailable }}）</el-radio-button>
        </el-radio-group>

        <div v-for="(p, i) in passengers" :key="i" class="p-row">
          <el-tag size="small" type="primary" style="min-width: 58px; text-align: center;">
            P{{ i + 1 }} {{ selectedSeats[i] || '自动' }}
          </el-tag>
          <el-input v-model="p.name" placeholder="姓名" />
          <el-input v-model="p.idCard" placeholder="18位身份证号" />
          <el-input v-model="p.phone" placeholder="手机号" />
          <el-button v-if="passengers.length > 1" text type="danger" @click="removePassenger(i)">删除</el-button>
        </div>
        <el-button text type="primary" @click="passengers.push({name:'',idCard:'',phone:''})">+ 添加乘机人</el-button>

        <div class="price-box">
          <div class="orig" v-if="Number(pricing.discountAmount) > 0">
            原价：¥{{ pricing.originalTotal }}　会员立减：-¥{{ pricing.discountAmount }}
          </div>
          <div class="total">实付合计：¥{{ pricing.finalTotal }}</div>
        </div>

        <el-button type="primary" size="large" :loading="loading" @click="submit">确认选座并从航空钱包支付</el-button>
      </el-card>

      <SeatMapPicker
        :aircraft-type="flight.aircraftType"
        :cabin-type="cabinType"
        :occupied-seats="occupiedSeats"
        v-model:selected-seats="selectedSeats"
        :max-selectable="passengers.length"
      />
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import http from '../../api/http'
import { useAuthStore } from '../../stores/auth'
import { calculateVipPricing, newOperationId } from '../../utils/pricing'
import SeatMapPicker from '../../components/SeatMapPicker.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const flight = ref(null)
const cabinType = ref('ECONOMY')
const passengers = ref([{ name: '', idCard: '', phone: '' }])
const occupiedSeats = ref([])
const selectedSeats = ref([])
const loading = ref(false)
const vipLevels = ref([])
const passengerUsers = ref([])
const targetUserId = ref(null)
const vipCode = ref('')
let createOpId = newOperationId()

const activeDiscountRate = computed(() => {
  if (vipCode.value) {
    const found = vipLevels.value.find((v) => v.code === vipCode.value)
    if (found) return Number(found.discountRate)
  }
  return Number(auth.user?.discountRate || 1)
})

const pricing = computed(() => {
  if (!flight.value) return calculateVipPricing(0, 0, 1)
  const price = cabinType.value === 'BUSINESS' ? Number(flight.value.businessPrice) : Number(flight.value.economyPrice)
  return calculateVipPricing(price, passengers.value.length, activeDiscountRate.value)
})

function removePassenger(idx) {
  passengers.value.splice(idx, 1)
  if (selectedSeats.value.length > passengers.value.length) {
    selectedSeats.value = selectedSeats.value.slice(0, passengers.value.length)
  }
}

onMounted(async () => {
  const [f, seatsData] = await Promise.all([
    http.get('/flights/' + route.params.id),
    http.get(`/flights/${route.params.id}/seats`).catch(() => ({ occupiedSeats: [] }))
  ])
  flight.value = f
  occupiedSeats.value = seatsData?.occupiedSeats || []
  try {
    vipLevels.value = await http.get('/users/vip-levels')
  } catch { /* ignore */ }
  if (auth.isAgent) {
    try {
      const data = await http.get('/agent/passengers', { params: { page: 1, size: 50 } })
      passengerUsers.value = data.records || []
    } catch { /* ignore */ }
  }
})

async function submit() {
  for (const passenger of passengers.value) {
    if (!passenger.name?.trim()) {
      ElMessage.error('请填写乘机人姓名')
      return
    }
    if (!/^[0-9]{17}[0-9Xx]$/.test(passenger.idCard || '')) {
      ElMessage.error('身份证号必须为18位有效格式')
      return
    }
  }
  loading.value = true
  try {
    const payload = {
      flightId: Number(route.params.id),
      cabinType: cabinType.value,
      passengers: passengers.value.map((p, idx) => ({
        ...p,
        seatNo: selectedSeats.value[idx] || null
      })),
      targetUserId: targetUserId.value || null,
      vipCode: vipCode.value || null
    }
    const order = await http.post('/orders', payload, { headers: { 'Idempotency-Key': createOpId } })
    createOpId = newOperationId()
    const payOpId = newOperationId()
    await http.post(`/orders/${order.order.id}/pay`, {}, { headers: { 'Idempotency-Key': payOpId } })
    await auth.refreshProfile().catch(() => {})
    ElMessage.success('选座并扣款成功，已出票')
    router.push('/orders/' + order.order.id)
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.book-grid { display: grid; grid-template-columns: 1.25fr 0.95fr; gap: 18px; align-items: start; }
.flight-banner { display: flex; gap: 12px; align-items: center; color: #334155; font-size: 14px; flex-wrap: wrap; }
.flight-banner .time { color: #64748b; font-size: 13px; }
.p-row { display:flex; align-items: center; gap:8px; margin-bottom:10px; }
.price-box { margin: 14px 0; }
.orig { color: #64748b; font-size: 13px; margin-bottom: 4px; }
.total { font-size: 22px; font-weight: 800; color:#1d4ed8; }
@media (max-width: 960px) {
  .book-grid { grid-template-columns: 1fr; }
}
</style>
