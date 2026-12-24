<template>
  <div class="page-container">
    <el-card>
      <template #header>
        <div class="card-header">
          <div>
            <span>充值赠送规则</span>
            <p class="header-tip">充值满门槛金额时，按命中的最高一档赠送金额进入余额（不累加）。规则只对之后创建的充值单生效。</p>
          </div>
          <el-button type="primary" @click="openDialog()">新增规则</el-button>
        </div>
      </template>
      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column label="充值门槛" width="140">
          <template #default="{ row }">满 ¥{{ fmt(row.minAmount) }}</template>
        </el-table-column>
        <el-table-column label="赠送金额" width="140">
          <template #default="{ row }">送 ¥{{ fmt(row.giftAmount) }}</template>
        </el-table-column>
        <el-table-column label="示例" min-width="200">
          <template #default="{ row }">
            充 ¥{{ fmt(row.minAmount) }} 到账 ¥{{ fmt(Number(row.minAmount) + Number(row.giftAmount)) }}
          </template>
        </el-table-column>
        <el-table-column prop="sortOrder" label="排序" width="80" />
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-switch
              :model-value="row.status === 1"
              @change="(val) => handleStatusChange(row, val)"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="160">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDialog(row)">编辑</el-button>
            <el-popconfirm title="确认删除该规则？" @confirm="handleDelete(row.id)">
              <template #reference>
                <el-button link type="danger">删除</el-button>
              </template>
            </el-popconfirm>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog
      v-model="dialogVisible"
      :title="editingId ? '编辑充值赠送规则' : '新增充值赠送规则'"
      width="480px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px">
        <el-form-item label="充值门槛" prop="minAmount">
          <el-input-number v-model="form.minAmount" :min="0.01" :precision="2" :step="100" class="full-control" />
          <div class="form-tip">充值金额 ≥ 该值即命中（元）</div>
        </el-form-item>
        <el-form-item label="赠送金额" prop="giftAmount">
          <el-input-number v-model="form.giftAmount" :min="0.01" :precision="2" :step="5" class="full-control" />
          <div class="form-tip">必须小于充值门槛（元）</div>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sortOrder" :min="0" class="full-control" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleSubmit">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import {
  adminRechargeGiftList,
  adminRechargeGiftCreate,
  adminRechargeGiftUpdate,
  adminRechargeGiftStatus,
  adminRechargeGiftDelete
} from '@/api/business'

// 列表与弹窗状态
const loading = ref(false)
const list = ref([])
const dialogVisible = ref(false)
const editingId = ref(null)
const submitting = ref(false)
const formRef = ref(null)

const defaultForm = { minAmount: null, giftAmount: null, sortOrder: 0, status: 1 }
const form = reactive({ ...defaultForm })

// 前端校验与后端保持一致：门槛 > 0，赠送 > 0 且 < 门槛
const validateGift = (_rule, value, callback) => {
  if (value == null || value <= 0) return callback(new Error('赠送金额必须大于0'))
  if (form.minAmount != null && value >= form.minAmount) return callback(new Error('赠送金额必须小于充值门槛'))
  callback()
}
const rules = {
  minAmount: [{ required: true, message: '请输入充值门槛', trigger: 'change' }],
  giftAmount: [{ required: true, validator: validateGift, trigger: 'change' }]
}

const fmt = (v) => Number(v || 0).toFixed(2)

async function fetchData() {
  loading.value = true
  try {
    const res = await adminRechargeGiftList()
    list.value = res.data || []
  } finally {
    loading.value = false
  }
}

function openDialog(row) {
  editingId.value = row?.id || null
  Object.assign(form, row
    ? { minAmount: Number(row.minAmount), giftAmount: Number(row.giftAmount), sortOrder: row.sortOrder ?? 0, status: row.status }
    : defaultForm)
  dialogVisible.value = true
}

async function handleSubmit() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    const payload = {
      minAmount: form.minAmount,
      giftAmount: form.giftAmount,
      sortOrder: form.sortOrder,
      status: form.status
    }
    if (editingId.value) {
      await adminRechargeGiftUpdate({ ...payload, id: editingId.value })
    } else {
      await adminRechargeGiftCreate(payload)
    }
    ElMessage.success('操作成功')
    dialogVisible.value = false
    fetchData()
  } finally {
    submitting.value = false
  }
}

// 启停失败（如门槛重复）时回读列表，恢复开关真实状态
async function handleStatusChange(row, enabled) {
  try {
    await adminRechargeGiftStatus(row.id, enabled ? 1 : 0)
    ElMessage.success(enabled ? '已启用' : '已停用')
  } finally {
    fetchData()
  }
}

async function handleDelete(id) {
  await adminRechargeGiftDelete(id)
  ElMessage.success('删除成功')
  fetchData()
}

onMounted(fetchData)
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
}
.header-tip {
  margin: 4px 0 0;
  font-size: 13px;
  font-weight: 400;
  color: #7b8798;
}
.full-control {
  width: 100%;
}
.form-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.5;
}
</style>
