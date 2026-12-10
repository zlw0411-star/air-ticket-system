<template>
  <div>
    <div class="hero">
      <div class="page-wrap hero-inner">
        <div class="hero-badge">在线机舱选座 · 常旅客 VIP 礼遇 · 航空钱包秒级出票 · 智能航旅助手</div>
        <h1>下一代智能航空订票平台</h1>
        <p>覆盖国内主要直飞航线，支持实时机舱选座、会员折扣购票与在线改签退票</p>

        <div class="search-card">
          <el-form :inline="true" :model="query" class="search-form">
            <el-form-item label="出发城市">
              <el-select v-model="query.departureCity" filterable allow-create default-first-option placeholder="出发地" style="width:150px">
                <el-option v-for="c in cities" :key="c" :label="c" :value="c" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button circle size="small" title="互换出发/到达城市" @click="swapCities">⇄</el-button>
            </el-form-item>
            <el-form-item label="到达城市">
              <el-select v-model="query.arrivalCity" filterable allow-create default-first-option placeholder="目的地" style="width:150px">
                <el-option v-for="c in cities" :key="'a'+c" :label="c" :value="c" />
              </el-select>
            </el-form-item>
            <el-form-item label="出发日期">
              <el-date-picker v-model="query.date" value-format="YYYY-MM-DD" style="width:160px" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" size="large" @click="search">搜索航班</el-button>
            </el-form-item>
          </el-form>
        </div>
      </div>
    </div>

    <div class="page-wrap">
      <!-- 登录后直出航空钱包与 VIP 晋级驾驶舱 -->
      <div v-if="auth.isLogin" class="cockpit-card">
        <div class="cockpit-left">
          <div class="cockpit-title">
            <span>{{ auth.user?.realName || auth.user?.username }}</span>
            <el-tag type="success" effect="dark" size="small">
              {{ auth.user?.vipName || '普通会员' }} · {{ Math.round((auth.user?.discountRate || 1) * 100) }}% 折
            </el-tag>
            <el-tag v-if="auth.user?.role === 'AGENT'" type="warning" effect="dark" size="small">值机代理</el-tag>
          </div>
          <div class="vip-progress">
            <div class="vip-progress-head">
              <span>累计消费 ¥{{ Number(wallet.totalSpent || 0).toFixed(2) }}</span>
              <span v-if="nextVip">距离「{{ nextVip.name }}（{{ Math.round(nextVip.discountRate * 100) }}%）」还差 ¥{{ remainingToNext }}</span>
              <span v-else>已达到最高常旅客等级</span>
            </div>
            <el-progress :percentage="vipProgressPercent" :stroke-width="8" :show-text="false" color="#2563eb" />
          </div>
        </div>
        <div class="cockpit-right">
          <div class="wallet-quick">
            <div class="wallet-label">航空钱包可用余额</div>
            <div class="wallet-val">¥{{ Number(wallet.balance || 0).toFixed(2) }}</div>
          </div>
          <div class="cockpit-actions">
            <el-button type="primary" @click="$router.push('/wallet')">充值 / 流水</el-button>
            <el-button @click="$router.push('/orders')">我的行程</el-button>
          </div>
        </div>
      </div>

      <!-- 热门航线一键直达 -->
      <div class="section-head">
        <h3>热门航线直达</h3>
        <span class="sub">点击航线卡片立即查看实时余票与 VIP 折后价</span>
      </div>
      <div class="route-grid">
        <div v-for="r in hotRoutes" :key="r.dep + r.arr" class="route-card" @click="quickSearch(r.dep, r.arr)">
          <div class="route-top">
            <span class="route-cities">{{ r.dep }} <span class="arrow">✈</span> {{ r.arr }}</span>
            <el-tag size="small" type="primary" effect="plain">{{ r.tag }}</el-tag>
          </div>
          <div class="route-bottom">
            <span class="route-desc">{{ r.desc }}</span>
            <span class="route-go">选座购票 →</span>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import http from '../../api/http'
import { useAuthStore } from '../../stores/auth'

const router = useRouter()
const auth = useAuthStore()

const cities = ref([])
const wallet = ref({ balance: 0, totalSpent: 0 })
const vipLevels = ref([])
const query = reactive({ departureCity: '北京', arrivalCity: '上海', date: '' })

const hotRoutes = [
  { dep: '北京', arr: '上海', tag: '京沪快线', desc: '高频商务直飞 · 支持在线选座' },
  { dep: '上海', arr: '北京', tag: '热门往返', desc: '经济舱 / 商务舱实时余票' },
  { dep: '广州', arr: '北京', tag: '南北干线', desc: '常旅客 VIP 享最低 85 折' },
  { dep: '上海', arr: '成都', tag: '西南精选', desc: '支持起飞前 2 小时在线改签' },
  { dep: '深圳', arr: '上海', tag: '湾区直达', desc: '航空钱包秒级出票' },
  { dep: '成都', arr: '北京', tag: '天府直飞', desc: '阶梯退票原路退回钱包' }
]

const nextVip = computed(() => {
  const spent = Number(wallet.value.totalSpent || 0)
  return vipLevels.value
    .filter((v) => v.enabled && Number(v.minSpend) > spent)
    .sort((a, b) => Number(a.minSpend) - Number(b.minSpend))[0] || null
})

const remainingToNext = computed(() => {
  if (!nextVip.value) return '0.00'
  return Math.max(0, Number(nextVip.value.minSpend) - Number(wallet.value.totalSpent || 0)).toFixed(2)
})

const vipProgressPercent = computed(() => {
  if (!nextVip.value) return 100
  const spent = Number(wallet.value.totalSpent || 0)
  const target = Number(nextVip.value.minSpend || 1)
  return Math.min(100, Math.round((spent / target) * 100))
})

function swapCities() {
  const tmp = query.departureCity
  query.departureCity = query.arrivalCity
  query.arrivalCity = tmp
}

function search() {
  router.push({ path: '/flights', query: { ...query } })
}

function quickSearch(dep, arr) {
  router.push({ path: '/flights', query: { departureCity: dep, arrivalCity: arr } })
}

onMounted(async () => {
  cities.value = await http.get('/flights/cities')
  if (auth.isLogin) {
    try {
      const [w, vips] = await Promise.all([http.get('/wallet'), http.get('/users/vip-levels')])
      wallet.value = w || { balance: 0, totalSpent: 0 }
      vipLevels.value = vips || []
    } catch { /* ignore */ }
  }
})
</script>

<style scoped>
.hero-inner { padding-top: 8px; padding-bottom: 0; }
.hero-badge {
  display: inline-block;
  padding: 5px 12px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.14);
  border: 1px solid rgba(255, 255, 255, 0.22);
  font-size: 12px;
  margin-bottom: 14px;
  letter-spacing: 0.3px;
}
.search-form { display: flex; flex-wrap: wrap; align-items: center; }

.cockpit-card {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 24px;
  background: #fff;
  border: 1px solid #dbeafe;
  border-radius: 16px;
  padding: 20px 24px;
  margin-bottom: 28px;
  box-shadow: 0 10px 30px rgba(37, 99, 235, 0.08);
}
.cockpit-left { flex: 1; }
.cockpit-title { display: flex; align-items: center; gap: 10px; font-size: 18px; font-weight: 700; color: #0f172a; margin-bottom: 12px; }
.vip-progress-head { display: flex; justify-content: space-between; font-size: 12px; color: #64748b; margin-bottom: 6px; }
.cockpit-right { display: flex; align-items: center; gap: 20px; }
.wallet-quick { text-align: right; }
.wallet-label { font-size: 12px; color: #64748b; }
.wallet-val { font-size: 26px; font-weight: 800; color: #1d4ed8; }
.cockpit-actions { display: flex; gap: 8px; }

.section-head { display: flex; align-items: baseline; gap: 12px; margin-bottom: 14px; }
.section-head h3 { margin: 0; font-size: 20px; color: #0f172a; }
.section-head .sub { font-size: 13px; color: #64748b; }

.route-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 16px; }
.route-card {
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 14px;
  padding: 18px;
  cursor: pointer;
  transition: all 0.2s ease;
}
.route-card:hover {
  border-color: #2563eb;
  transform: translateY(-3px);
  box-shadow: 0 12px 24px rgba(37, 99, 235, 0.1);
}
.route-top { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.route-cities { font-size: 17px; font-weight: 700; color: #0f172a; }
.arrow { color: #2563eb; margin: 0 4px; }
.route-bottom { display: flex; justify-content: space-between; align-items: center; font-size: 12px; }
.route-desc { color: #64748b; }
.route-go { color: #2563eb; font-weight: 600; }

@media (max-width: 900px) {
  .cockpit-card { flex-direction: column; align-items: flex-start; }
  .route-grid { grid-template-columns: 1fr; }
}
</style>
