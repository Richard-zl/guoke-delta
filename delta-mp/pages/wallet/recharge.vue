<template>
  <view class="recharge-page">
    <view class="amount-card">
      <text class="label">充值金额</text>
      <view class="amount-row">
        <text class="currency">¥</text>
        <text class="amount">{{ displayAmount }}</text>
      </view>
      <text class="points">预计到账后赠送 {{ previewPoints }} 积分</text>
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
import { createRecharge } from '@/api/pay'
import { isMpWeixin } from '@/utils/platform'
import { blockIfUnderReview } from '@/composables/useAuditGuard'
import { useWeworkCs } from '@/composables/useWeworkCs'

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

onShow(async () => {
  await blockIfUnderReview()
})

function selectPreset(item) {
  selected.value = item
  customAmount.value = ''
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
  if (submitting.value) return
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
