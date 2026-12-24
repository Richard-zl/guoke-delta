<template>
  <!-- 审核期不渲染充值内容，避免审核员看到充值流程 -->
  <AuditPlaceholder v-if="pageBlocked" />
  <view v-else class="recharge-page">
    <view class="amount-card">
      <text class="label">充值金额</text>
      <view class="amount-row">
        <text class="currency">¥</text>
        <text class="amount">{{ displayAmount }}</text>
      </view>
      <text class="points">预计到账后赠送 {{ previewPoints }} 积分</text>
      <text v-if="matchedGift > 0" class="gift">赠送 ¥{{ money(matchedGift) }}，到账 ¥{{ money(arrivalAmount) }}</text>
    </view>

    <view class="preset-grid">
      <view
        v-for="item in presets"
        :key="item"
        class="preset"
        :class="{ active: selected === item && !customAmount }"
        @click="selectPreset(item)"
      >
        ¥{{ item }}
      </view>
    </view>

    <!-- 充值满赠档位：点击直接选中门槛金额；无规则时整块不展示 -->
    <view class="gift-tags" v-if="giftRules.length > 0">
      <view
        v-for="rule in giftRules"
        :key="rule.min"
        class="gift-tag"
        :class="{ active: Number(amountText) === rule.min }"
        @click="selectAmount(rule.min)"
      >
        充 {{ rule.min }} 送 {{ rule.gift }}
      </view>
    </view>

    <view class="custom-box">
      <text class="custom-label">其他金额</text>
      <input
        class="custom-input"
        type="digit"
        :value="customAmount"
        placeholder="1～50000，最多两位小数"
        placeholder-class="placeholder"
        @input="onCustomInput"
      />
    </view>

    <view class="tips">点击后将打开客服，请在收到的链接里完成支付。款项由服务号收取，支付成功后余额立即到账。</view>

    <view class="btn-pay" :class="{ disabled: submitting }" @click="submit">
      {{ submitting ? '处理中...' : '联系客服支付' }}
    </view>
  </view>
</template>

<script setup>
import { ref, computed } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { createRecharge, getRechargeGiftRules } from '@/api/pay'
import { isMpWeixin } from '@/utils/platform'
import { useAuditPageGuard } from '@/composables/useAuditPageGuard'
import AuditPlaceholder from '@/components/AuditPlaceholder.vue'
import { useWeworkCs } from '@/composables/useWeworkCs'

// 审核期占位：未确认非审核期前不渲染、不请求、不允许提交
const { pageBlocked, resolveAuditState } = useAuditPageGuard({ failClosed: true })
const { openWeworkCs } = useWeworkCs()

const presets = [100, 500, 1000, 2000, 5000, 10000]
const selected = ref(100)
const customAmount = ref('')
const submitting = ref(false)

/** 与后端 PointsService 储值规则一致：floor(金额 × 7 × 倍率) */
function calcPoints(amount) {
  const value = Number(amount)
  if (!value || value <= 0) return 0
  let multiplier = 1
  if (value >= 10000) multiplier = 1.5
  else if (value >= 8000) multiplier = 1.3
  else if (value >= 5000) multiplier = 1.2
  else if (value >= 2000) multiplier = 1.1
  return Math.floor(value * 7 * multiplier)
}

const amountText = computed(() => {
  if (customAmount.value) return customAmount.value
  return String(selected.value)
})

const displayAmount = computed(() => amountText.value || '0')
const previewPoints = computed(() => calcPoints(amountText.value))

/** 充值满赠档位：{ min 门槛, gift 赠送 }，按门槛升序 */
const giftRules = ref([])

/** 当前金额命中的赠送金额（取满足门槛的最高一档，与后端 RechargeGiftRules 一致） */
const matchedGift = computed(() => {
  const value = Number(amountText.value)
  if (!value || value <= 0) return 0
  let best = null
  for (const rule of giftRules.value) {
    if (value >= rule.min && (!best || rule.min > best.min)) best = rule
  }
  return best ? best.gift : 0
})

/** 到账金额 = 本金 + 赠送（仅展示用，实际以服务端入账为准） */
const arrivalAmount = computed(() => Number(amountText.value || 0) + matchedGift.value)

function money(value) {
  return Number(value || 0).toFixed(2)
}

async function loadGiftRules() {
  try {
    const res = await getRechargeGiftRules()
    giftRules.value = (res.data || [])
      .map(r => ({ min: Number(r.minAmount), gift: Number(r.giftAmount) }))
      .sort((a, b) => a.min - b.min)
  } catch (e) {
    // 拉取失败时按无规则处理，页面与改动前一致
    giftRules.value = []
  }
}

onShow(async () => {
  // 审核期直接返回，不拉取满赠规则
  if (await resolveAuditState()) return
  loadGiftRules()
})

function selectPreset(item) {
  selected.value = item
  customAmount.value = ''
}

/** 选中任意金额：预设金额走按钮选中态，其他金额填入自定义输入框 */
function selectAmount(value) {
  if (presets.includes(value)) {
    selectPreset(value)
  } else {
    selected.value = null
    customAmount.value = String(value)
  }
}

function onCustomInput(e) {
  customAmount.value = String(e.detail.value || '').trim()
}

function validateAmount(text) {
  if (!/^\d+(\.\d{1,2})?$/.test(text)) return '请输入正确金额'
  const value = Number(text)
  if (value < 1) return '充值金额不能低于1元'
  if (value > 50000) return '单笔充值不能超过50000元'
  return ''
}

async function submit() {
  if (submitting.value || pageBlocked.value) return
  if (!isMpWeixin()) {
    uni.showToast({ title: '请在微信小程序中充值', icon: 'none' })
    return
  }
  const text = amountText.value
  const error = validateAmount(text)
  if (error) {
    uni.showToast({ title: error, icon: 'none' })
    return
  }

  submitting.value = true
  try {
    // 只拿客服支付凭证，真正扣款发生在服务号 H5
    const res = await createRecharge(text)
    const token = res.data?.token
    const serviceUrl = res.data?.serviceUrl
    const corpId = res.data?.corpId
    if (!token || !serviceUrl) {
      uni.showToast({ title: '获取支付凭证失败', icon: 'none' })
      return
    }
    await openWeworkCs({ scene: 'pay', payToken: token, serviceUrl, corpId })
  } catch (e) {
    uni.showToast({ title: e?.msg || '发起充值失败', icon: 'none' })
  } finally {
    submitting.value = false
  }
}
</script>

<style lang="scss" scoped>
.recharge-page { min-height: 100vh; background: #f1f5f9; padding: 24rpx; box-sizing: border-box; }
.amount-card {
  background: #ffffff;
  border-radius: 16rpx;
  padding: 40rpx 32rpx;
  text-align: center;
  .label { font-size: 26rpx; color: #64748b; }
  .amount-row { display: flex; align-items: baseline; justify-content: center; margin-top: 16rpx; }
  .currency { font-size: 36rpx; color: #ff4544; font-weight: bold; margin-right: 8rpx; }
  .amount { font-size: 64rpx; color: #1e293b; font-weight: bold; }
  .points { display: block; margin-top: 16rpx; font-size: 24rpx; color: #ff9900; }
  .gift { display: block; margin-top: 8rpx; font-size: 24rpx; color: #ff4544; }
}
.gift-tags { display: flex; flex-wrap: wrap; gap: 16rpx; margin-top: 20rpx; }
.gift-tag {
  padding: 8rpx 20rpx;
  font-size: 22rpx;
  color: #ff4544;
  background: #fff5f5;
  border: 1rpx solid rgba(255, 69, 68, 0.2);
  border-radius: 8rpx;
  &.active { border-color: #ff4544; font-weight: bold; }
}
.preset-grid { display: flex; flex-wrap: wrap; gap: 20rpx; margin-top: 24rpx; }
.preset {
  width: calc((100% - 40rpx) / 3);
  height: 88rpx;
  line-height: 88rpx;
  text-align: center;
  background: #ffffff;
  border-radius: 12rpx;
  border: 2rpx solid #e2e8f0;
  font-size: 30rpx;
  color: #1e293b;
  box-sizing: border-box;
  &.active { border-color: #ff4544; color: #ff4544; background: #fff5f5; font-weight: bold; }
}
.custom-box {
  margin-top: 24rpx;
  background: #ffffff;
  border-radius: 12rpx;
  padding: 24rpx;
  display: flex;
  align-items: center;
  .custom-label { font-size: 28rpx; color: #1e293b; margin-right: 24rpx; }
  .custom-input { flex: 1; font-size: 30rpx; color: #1e293b; }
  .placeholder { color: #94a3b8; }
}
.tips { margin: 24rpx 8rpx 0; font-size: 24rpx; color: #94a3b8; line-height: 1.6; }
.btn-pay {
  margin-top: 48rpx;
  height: 88rpx;
  line-height: 88rpx;
  text-align: center;
  background: linear-gradient(135deg, #ff4544, #e63939);
  color: #ffffff;
  font-weight: bold;
  font-size: 32rpx;
  border-radius: 999rpx;
  &.disabled { background: #e2e8f0; color: #94a3b8; }
}
</style>
