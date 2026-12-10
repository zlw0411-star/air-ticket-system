<template>
  <div>
    <el-form :inline="true">
      <el-form-item><el-input v-model="keyword" placeholder="用户名/姓名/手机" /></el-form-item>
      <el-form-item><el-button type="primary" @click="load">查询</el-button></el-form-item>
    </el-form>
    <el-table :data="list">
      <el-table-column prop="username" label="用户名" />
      <el-table-column prop="realName" label="姓名" />
      <el-table-column prop="phone" label="手机" />
      <el-table-column label="角色" width="100">
        <template #default="{ row }">{{ roleText(row.role) }}</template>
      </el-table-column>
      <el-table-column label="会员等级" width="200">
        <template #default="{ row }">
          <el-select :model-value="row.vipLevelId" size="small" style="width: 150px" @change="(val) => assignVip(row, val)">
            <el-option v-for="v in vipLevels" :key="v.id" :label="`${v.name} (${Math.round(v.discountRate * 100)}%)`" :value="v.id" />
          </el-select>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="80">
        <template #default="{ row }">{{ row.enabled ? '启用' : '禁用' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="100">
        <template #default="{ row }">
          <el-button text @click="toggle(row)">{{ row.enabled ? '禁用' : '启用' }}</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination v-model:current-page="page" :total="total" :page-size="10" @current-change="load" />
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../../api/http'

const keyword = ref('')
const list = ref([])
const vipLevels = ref([])
const total = ref(0)
const page = ref(1)

function roleText(r) {
  return ({ ADMIN: '管理员', AGENT: '值机代理', PASSENGER: '乘客' })[r] || r
}

async function load() {
  const data = await http.get('/admin/users', { params: { keyword: keyword.value, page: page.value, size: 10 } })
  list.value = data.records
  total.value = data.total
}

async function toggle(row) {
  await http.put(`/admin/users/${row.id}/status`, { enabled: !row.enabled })
  load()
}

async function assignVip(row, vipLevelId) {
  await http.put(`/admin/users/${row.id}/vip`, { vipLevelId })
  ElMessage.success('会员等级已更新')
  load()
}

onMounted(async () => {
  vipLevels.value = await http.get('/admin/vip-levels')
  await load()
})
</script>
