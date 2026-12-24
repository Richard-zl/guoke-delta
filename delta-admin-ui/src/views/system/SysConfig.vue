<template>
  <div class="page-container">
    <el-card>
      <template #header><div class="card-header"><span>系统配置</span><el-button type="primary" :loading="submitting" @click="handleSave">保存配置</el-button></div></template>
      <el-tabs v-model="activeGroup" v-if="groupNames.length > 1">
        <el-tab-pane v-for="g in groupNames" :key="g" :label="g" :name="g" />
      </el-tabs>
      <el-form v-loading="loading" label-width="200px" class="config-form">
        <el-form-item v-for="item in filteredList" :key="item.configKey" :label="item.configName || item.configKey">
          <el-tree-select
            v-if="isCategoryBlacklistKey(item.configKey)"
            :model-value="splitCategoryIds(item.configValue)"
            :data="categoryTree"
            multiple
            show-checkbox
            check-strictly
            :render-after-expand="false"
            :props="{ label: 'name', value: 'id', children: 'children' }"
            node-key="id"
            :placeholder="categoryBlacklistPlaceholder(item.configKey)"
            style="width: 420px"
            @update:model-value="(vals) => item.configValue = (vals || []).join(',')"
          />
          <el-input v-else-if="item.valueType === 'text' || !item.valueType" v-model="item.configValue" />
          <el-input-number v-else-if="item.valueType === 'number'" v-model.number="item.configValue" :controls="false" style="width:200px" />
          <el-select v-else-if="item.valueType === 'select'" v-model="item.configValue" style="width:200px">
            <el-option v-for="opt in parseSelectOptions(item.remark)" :key="opt.value" :label="opt.label" :value="opt.value" />
          </el-select>
          <el-switch v-else-if="item.valueType === 'boolean'" v-model="item.configValue" active-value="true" inactive-value="false" />
          <el-input v-else-if="item.valueType === 'textarea'" v-model="item.configValue" type="textarea" :rows="3" />
          <ImageUpload v-else-if="item.valueType === 'image'" v-model="item.configValue" />
          <div class="config-desc" v-if="item.remark">{{ item.remark }}</div>
        </el-form-item>
        <el-empty v-if="!loading && filteredList.length === 0" description="暂无配置项" />
      </el-form>
    </el-card>
  </div>
</template>
<script setup>
import { ref, computed, onMounted } from 'vue'
import { getSysConfigList, batchUpdateSysConfig } from '@/api/system'
import { getCategoryTree } from '@/api/product'
import { ElMessage } from 'element-plus'
import ImageUpload from '@/components/ImageUpload.vue'
const loading = ref(false), submitting = ref(false)
const configList = ref([])
const categoryTree = ref([])
const activeGroup = ref('')
const groupNames = computed(() => {
  const groups = [...new Set(configList.value.map(c => c.configGroup || '默认'))]
  return groups.length ? groups : ['默认']
})
const filteredList = computed(() => {
  // 只显示有 configName 的配置项
  const named = configList.value.filter(c => c.configName)
  if (groupNames.value.length <= 1) return named
  const g = activeGroup.value || groupNames.value[0]
  return named.filter(c => (c.configGroup || '默认') === g)
})
function parseSelectOptions(remark) {
  if (!remark) return []
  try {
    const parsed = JSON.parse(remark)
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
}
function isCategoryBlacklistKey(key) {
  return key === 'order.first_order_rebate_exclude_category_ids' || key === 'order.coupon_exclude_category_ids'
}
function categoryBlacklistPlaceholder(key) {
  if (key === 'order.coupon_exclude_category_ids') return '选择不可使用折扣券/优惠券的分类'
  return '选择不参与首单折扣的分类'
}
function splitCategoryIds(value) {
  if (!value) return []
  return String(value).split(',').map(s => Number(s.trim())).filter(n => Number.isFinite(n) && n > 0)
}
async function fetchData() {
  loading.value = true
  try {
    const [configRes, categoryRes] = await Promise.all([getSysConfigList(), getCategoryTree()])
    configList.value = configRes.data || []
    categoryTree.value = categoryRes.data || []
    if (groupNames.value.length && !activeGroup.value) activeGroup.value = groupNames.value[0]
  } finally { loading.value = false }
}
async function handleSave() {
  submitting.value = true
  try { await batchUpdateSysConfig(configList.value); ElMessage.success('保存成功') } finally { submitting.value = false }
}
onMounted(fetchData)
</script>
<style scoped>
.card-header { display: flex; justify-content: space-between; align-items: center; }
.config-form { max-width: 760px; }
.config-desc { color: #999; font-size: 12px; line-height: 1.4; margin-top: 4px; }
</style>
