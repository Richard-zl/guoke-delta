<template>
  <div class="page-container">
    <el-card>
      <template #header>
        <div class="card-header">
          <div>
            <span>用户资金流水</span>
            <p class="header-tip">全量记录用户余额变动（充值、充值赠送、订单支付、退款、管理员调账、首单返还/回收等），支持按用户、类型与日期追溯</p>
          </div>
        </div>
      </template>

      <el-form :inline="true" class="filter-bar" @submit.prevent="handleSearch">
        <el-form-item label="用户ID">
          <el-input v-model="query.userId" placeholder="精确用户ID" clearable style="width: 130px" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="用户">
          <el-input v-model="query.keyword" placeholder="昵称 / 手机号" clearable style="width: 170px" @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="query.type" placeholder="全部类型" clearable style="width: 150px">
            <el-option v-for="opt in typeOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="时间">
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            style="width: 240px"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column prop="id" label="流水ID" width="90" />
        <el-table-column label="用户" min-width="160">
          <template #default="{ row }">
            <div>{{ row.userNickname || '-' }} <span class="sub-text">(ID: {{ row.userId }})</span></div>
            <div v-if="row.userPhone" class="sub-text">{{ row.userPhone }}</div>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="130">
          <template #default="{ row }">
            <el-tag :type="typeTag(row.type)" size="small">{{ typeLabel(row.type) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="变动金额" width="120" align="right">
          <template #default="{ row }">
            <span :class="amountClass(row)">{{ formatSignedAmount(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="变动前余额" width="115" align="right">
          <template #default="{ row }">¥{{ fmt(row.balanceBefore) }}</template>
        </el-table-column>
        <el-table-column label="变动后余额" width="115" align="right">
          <template #default="{ row }">¥{{ fmt(row.balanceAfter) }}</template>
        </el-table-column>
        <el-table-column label="关联单号" min-width="190">
          <template #default="{ row }">
            <div v-if="row.orderNo">订单：{{ row.orderNo }}</div>
            <div v-if="row.paymentNo">支付：{{ row.paymentNo }}</div>
            <span v-if="!row.orderNo && !row.paymentNo" class="sub-text">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="180" show-overflow-tooltip />
        <el-table-column prop="createdAt" label="时间" width="170" />
      </el-table>

      <Pagination :total="total" v-model:page="query.pageNum" v-model:limit="query.pageSize" @pagination="fetchData" />
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import { adminUserTransactions } from '@/api/business'
import Pagination from '@/components/Pagination.vue'

const route = useRoute()

// 所有涉钱流水类型（含后续首单折扣与组合支付预留类型）
const TYPE_META = {
  RECHARGE: { label: '账户充值', tag: 'success' },
  RECHARGE_GIFT: { label: '充值赠送', tag: 'success' },
  CONSUMPTION: { label: '订单支付', tag: 'warning' },
  BALANCE_PAY: { label: '余额支付', tag: 'warning' },
  REFUND: { label: '订单退款', tag: 'info' },
  ADMIN_RECHARGE: { label: '管理员补款', tag: 'primary' },
  ADMIN_DEDUCT: { label: '管理员扣款', tag: 'danger' },
  FIRST_ORDER_REBATE: { label: '首单返还', tag: 'success' },
  FIRST_ORDER_REBATE_CLAWBACK: { label: '首单返还回收', tag: 'danger' },
  BALANCE_FREEZE: { label: '余额冻结', tag: 'info' },
  BALANCE_UNFREEZE: { label: '余额解冻', tag: 'info' }
}

const typeOptions = Object.entries(TYPE_META).map(([value, meta]) => ({ value, label: meta.label }))

const loading = ref(false)
const list = ref([])
const total = ref(0)
const dateRange = ref(null)
const query = reactive({
  pageNum: 1,
  pageSize: 20,
  userId: '',
  keyword: '',
  type: ''
})

const fmt = (v) => Number(v || 0).toFixed(2)
const typeLabel = (type) => TYPE_META[type]?.label || type || '-'
const typeTag = (type) => TYPE_META[type]?.tag || 'info'

// 兼容历史数据：ADMIN_DEDUCT 记录的是正数，展示时按变动后-变动前判断正负方向
function isDecrease(row) {
  const diff = Number(row.balanceAfter || 0) - Number(row.balanceBefore || 0)
  if (diff !== 0) return diff < 0
  return Number(row.amount || 0) < 0 || row.type === 'ADMIN_DEDUCT'
}

function amountClass(row) {
  return isDecrease(row) ? 'amount-minus' : 'amount-plus'
}

function formatSignedAmount(row) {
  const abs = Math.abs(Number(row.amount || 0)).toFixed(2)
  return isDecrease(row) ? `-¥${abs}` : `+¥${abs}`
}

async function fetchData() {
  loading.value = true
  try {
    const params = {
      pageNum: query.pageNum,
      pageSize: query.pageSize
    }
    if (query.userId && String(query.userId).trim()) params.userId = Number(query.userId)
    if (query.keyword && query.keyword.trim()) params.keyword = query.keyword.trim()
    if (query.type) params.type = query.type
    if (dateRange.value?.length === 2) {
      params.startDate = dateRange.value[0]
      params.endDate = dateRange.value[1]
    }
    const res = await adminUserTransactions(params)
    list.value = res.data?.records || []
    total.value = Number(res.data?.total || 0)
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  query.pageNum = 1
  fetchData()
}

function handleReset() {
  query.pageNum = 1
  query.userId = ''
  query.keyword = ''
  query.type = ''
  dateRange.value = null
  fetchData()
}

function syncFromRoute() {
  if (route.query.userId) {
    query.userId = String(route.query.userId)
    query.pageNum = 1
  }
}

watch(() => route.query.userId, () => {
  syncFromRoute()
  fetchData()
})

onMounted(() => {
  syncFromRoute()
  fetchData()
})
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.header-tip {
  margin: 4px 0 0;
  font-size: 13px;
  font-weight: 400;
  color: #7b8798;
}
.filter-bar {
  margin-bottom: 12px;
}
.sub-text {
  font-size: 12px;
  color: #909399;
}
.amount-plus {
  color: #16a34a;
  font-weight: 600;
}
.amount-minus {
  color: #dc2626;
  font-weight: 600;
}
</style>
