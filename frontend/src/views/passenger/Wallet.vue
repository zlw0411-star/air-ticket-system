<template>
  <div class="page-wrap">
    <div class="stat-grid">
      <div class="stat-card">
        <div class="label">航空钱包余额</div>
        <div class="value">¥{{ Number(wallet.balance || 0).toFixed(2) }}</div>
      </div>
      <div class="stat-card">
        <div class="label">累计消费</div>
        <div class="value">¥{{ Number(wallet.totalSpent || 0).toFixed(2) }}</div>
      </div>
      <div class="stat-card">
        <div class="label">当前会员等级</div>
        <div class="value">{{ auth.user?.vipName || '普通会员' }}</div>
      </div>
      <div class="stat-card">
        <div class="label">购票折扣</div>
        <div class="value">{{ Math.round((auth.user?.discountRate || 1) * 100) }}%</div>
      </div>
    </div>

    <el-alert
      v-if="ops.pending && ops.pending.kind === 'RECHARGE'"
      type="warning"
      show-icon
      :closable="false"
      style="margin-top: 16px"
      title="检测到上次充值请求未确认完成（已保留原幂等编号），请先核对流水后再安全重试"
    >
      <template #default>
        <div style="margin-top: 8px; display: flex; gap: 8px; align-items: center;">
          <span>金额：¥{{ ops.pending.amount }}　编号：{{ ops.pending.operationId }}</span>
          <el-button size="small" type="primary" :loading="recharging" @click="retryPending">使用原编号安全重试</el-button>
          <el-button size="small" @click="ops.clear()">已到账，清除提示</el-button>
        </div>
      </template>
    </el-alert>

    <el-card style="margin-top: 16px">
      <h3>钱包充值（支持端到端幂等防重）</h3>
      <el-form :inline="true" style="margin-top: 12px">
        <el-form-item label="充值金额">
          <el-input v-model="amount" placeholder="例如 1000.00" style="width: 180px" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="remark" placeholder="可选备注" style="width: 220px" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="recharging" @click="doRecharge()">确认充值</el-button>
          <el-button @click="amount = '1000.00'">快捷 +1000</el-button>
          <el-button @click="amount = '5000.00'">快捷 +5000</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card style="margin-top: 16px">
      <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px;">
        <h3 style="margin: 0">资金流水账本</h3>
        <div style="display: flex; gap: 8px;">
          <el-select v-model="bizType" placeholder="全部类型" clearable style="width: 150px" @change="loadTransactions">
            <el-option label="钱包充值" value="RECHARGE" />
            <el-option label="购票扣款" value="TICKET_PAY" />
            <el-option label="改签补差" value="RESCHEDULE_PAY" />
            <el-option label="改签退差" value="RESCHEDULE_REFUND" />
            <el-option label="退票退款" value="TICKET_REFUND" />
          </el-select>
          <el-button @click="exportCsv">导出 CSV</el-button>
        </div>
      </div>
      <el-table :data="transactions">
        <el-table-column prop="createdAt" label="时间" width="170" />
        <el-table-column label="业务类型" width="120">
          <template #default="{ row }">{{ bizTypeText(row.bizType) }}</template>
        </el-table-column>
        <el-table-column label="金额" width="120">
          <template #default="{ row }">
            <span :style="{ color: isIncome(row.bizType) ? '#16a34a' : '#dc2626', fontWeight: 600 }">
              {{ isIncome(row.bizType) ? '+' : '-' }}¥{{ Number(row.amount).toFixed(2) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="变动后余额" width="130">
          <template #default="{ row }">¥{{ Number(row.balanceAfter).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" />
        <el-table-column prop="operationId" label="幂等编号" width="220" show-overflow-tooltip />
      </el-table>
      <el-pagination
        v-model:current-page="page"
        :total="total"
        :page-size="10"
        style="margin-top: 12px"
        @current-change="loadTransactions"
      />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../../api/http'
import { useAuthStore } from '../../stores/auth'
import { useOperationsStore } from '../../stores/operations'
import { isValidMoneyInput, newOperationId } from '../../utils/pricing'
import type { PageResult, UserWallet, WalletTransaction } from '../../api/types'

const auth = useAuthStore()
const ops = useOperationsStore()

const wallet = ref<Partial<UserWallet>>({ balance: 0, totalSpent: 0 })
const transactions = ref<WalletTransaction[]>([])
const total = ref(0)
const page = ref(1)
const bizType = ref('')
const amount = ref('1000.00')
const remark = ref('在线充值')
const recharging = ref(false)

function isIncome(t: string) {
  return t === 'RECHARGE' || t === 'TICKET_REFUND' || t === 'RESCHEDULE_REFUND'
}

function bizTypeText(t: string) {
  const map: Record<string, string> = {
    RECHARGE: '钱包充值',
    TICKET_PAY: '购票扣款',
    RESCHEDULE_PAY: '改签补差',
    RESCHEDULE_REFUND: '改签退差',
    TICKET_REFUND: '退票退款'
  }
  return map[t] || t
}

async function loadWallet() {
  wallet.value = (await http.get('/wallet')) as unknown as UserWallet
}

async function loadTransactions() {
  const data = (await http.get('/wallet/transactions', {
    params: { bizType: bizType.value || undefined, page: page.value, size: 10 }
  })) as unknown as PageResult<WalletTransaction>
  transactions.value = data.records || []
  total.value = data.total || 0
}

async function doRecharge(reuseOpId?: string, reuseAmount?: string, reuseRemark?: string) {
  const amt = (reuseAmount ?? amount.value).trim()
  if (!isValidMoneyInput(amt)) {
    ElMessage.error('请输入大于 0 且最多两位小数的金额')
    return
  }
  const opId = reuseOpId || newOperationId()
  const desc = reuseRemark ?? remark.value
  const uid = auth.user?.id
  if (uid) {
    ops.setPending({ kind: 'RECHARGE', operationId: opId, amount: amt, remark: desc, createdAt: new Date().toISOString() }, uid)
  }

  recharging.value = true
  try {
    await http.post(
      '/wallet/recharge',
      { amount: Number(amt), remark: desc, operationId: opId },
      { headers: { 'Idempotency-Key': opId } }
    )
    ops.clear()
    ElMessage.success('充值成功')
    await Promise.all([loadWallet(), loadTransactions()])
  } finally {
    recharging.value = false
  }
}

async function retryPending() {
  if (!ops.pending || ops.pending.kind !== 'RECHARGE') return
  await doRecharge(ops.pending.operationId, ops.pending.amount, ops.pending.remark)
}

async function exportCsv() {
  const res = await http.get('/wallet/transactions/export', {
    params: { bizType: bizType.value || undefined },
    responseType: 'blob'
  })
  const blob = new Blob([res as unknown as BlobPart], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = 'wallet-transactions.csv'
  a.click()
  URL.revokeObjectURL(url)
}

onMounted(async () => {
  if (auth.user?.id) ops.restoreForUser(auth.user.id)
  await Promise.all([loadWallet(), loadTransactions()])
})
</script>
