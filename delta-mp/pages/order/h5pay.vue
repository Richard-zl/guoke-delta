<template>
  <view class="h5pay-page">
    <!-- 非微信浏览器：全屏拦截，不请求后端（Spec 决议 #11） -->
    <view v-if="state === 'blocked'" class="stage">
      <view class="sheet">
        <image class="sheet-icon" src="/static/icons/警示.svg" mode="aspectFit" />
        <text class="sheet-title">请在微信中打开</text>
        <text class="sheet-desc">请返回微信客服会话，点击链接后使用微信内置浏览器打开本页面完成支付</text>
      </view>
    </view>

    <!-- 加载：骨架跟支付卡片同形，避免数字出来时页面跳动 -->
    <view v-else-if="state === 'loading'" class="stage">
      <view class="pay-card" aria-busy="true" aria-label="正在加载支付信息">
        <view class="sk sk-label" />
        <view class="sk sk-amount" />
        <view class="sk sk-line" />
        <view class="sk sk-line short" />
      </view>
      <text class="loading-text">正在加载支付信息</text>
    </view>

    <!-- 失败/失效：不提供第二支付入口 -->
    <view v-else-if="state === 'error'" class="stage">
      <view class="sheet">
        <image class="sheet-icon" src="/static/icons/警示.svg" mode="aspectFit" />
        <text class="sheet-title">{{ errorTitle }}</text>
        <text class="sheet-desc">{{ errorMsg }}</text>
      </view>
    </view>

    <view v-else-if="state === 'success'" class="stage">
      <view class="sheet">
        <image class="sheet-icon" src="/static/icons/安全认证.svg" mode="aspectFit" />
        <text class="sheet-title">支付成功</text>
        <view class="hero-amount" aria-label="支付金额">
          <text class="currency">¥</text>
          <text class="amount-num">{{ money(order?.amount) }}</text>
        </view>
        <text v-if="order?.orderNo" class="order-no">{{ isRecharge ? '充值单号' : '订单号' }} {{ order.orderNo }}</text>
        <view
          class="btn-pay"
          role="button"
          :aria-label="isRecharge ? '返回钱包' : '返回订单列表'"
          @click="handleBackToMiniProgram"
        >{{ isRecharge ? '返回钱包' : '返回订单列表' }}</view>
        <text class="sheet-desc hint">{{ fallbackText }}</text>
      </view>
    </view>

    <!-- 待支付：金额是主信息，明细收进一张账单，底部只有一个主按钮 -->
    <view v-else class="pending">
      <view class="status-row">
        <text class="status-label">{{ expired ? '已超时' : '待支付' }}</text>
        <text v-if="!expired" class="count-pill">剩余 {{ formatCountdown }}</text>
        <text v-else class="count-pill expired">{{ isRecharge ? '请返回小程序重新充值' : '请返回小程序重新下单' }}</text>
      </view>

      <view class="pay-card">
        <text class="amount-label">{{ showCombo ? '微信支付' : '支付金额' }}</text>
        <view class="hero-amount" :aria-label="showCombo ? '微信支付金额' : '支付金额'">
          <text class="currency">¥</text>
          <text class="amount-num">{{ money(showCombo ? wechatPayAmount : order?.amount) }}</text>
        </view>
        <text v-if="order?.productName" class="product-name">{{ order.productName }}</text>

        <view v-if="hasReceipt" class="receipt">
          <view v-if="showCombo" class="receipt-row">
            <text>订单金额</text>
            <text class="num">¥{{ money(order?.amount) }}</text>
          </view>
          <view v-if="showCombo" class="receipt-row">
            <text>余额抵扣</text>
            <text class="num deduct">-¥{{ money(order?.balanceDeductAmount) }}</text>
          </view>
          <view v-if="order?.couponName" class="receipt-row">
            <text>优惠券 · {{ order.couponName }}</text>
            <text class="num deduct">-¥{{ money(order?.couponDiscountAmount) }}</text>
          </view>
          <view v-else-if="Number(order?.memberDiscountAmount) > 0" class="receipt-row">
            <text>{{ order.memberLevelName || '会员' }}折扣</text>
            <text class="num deduct">-¥{{ money(order.memberDiscountAmount) }}</text>
          </view>
          <view v-if="isRecharge && Number(order?.giftAmount) > 0" class="receipt-row">
            <text>充值赠送</text>
            <text class="num deduct">+¥{{ money(order.giftAmount) }}</text>
          </view>
          <view v-if="isRecharge && Number(order?.giftAmount) > 0" class="receipt-row">
            <text>到账金额</text>
            <text class="num">¥{{ money(Number(order.amount) + Number(order.giftAmount)) }}</text>
          </view>
        </view>
      </view>

      <view class="dock">
        <view
          class="btn-pay"
          :class="{ disabled: expired, busy: paying }"
          role="button"
          :aria-disabled="expired || paying"
          aria-label="微信支付"
          @click="handlePay"
        >
          <view v-if="paying" class="btn-spinner" />
          <text>{{ paying ? '支付处理中' : '微信支付' }}</text>
        </view>
        <view class="secure">
          <image class="secure-icon" src="/static/icons/安全认证.svg" mode="aspectFit" />
          <text>微信支付安全保障</text>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onUnmounted } from 'vue'
import { onLoad, onBackPress } from '@dcloudio/uni-app'
import { h5Oauth, h5Order, h5Prepay, h5ReleaseCombo, h5Jsconfig, h5MpAppId } from '@/api/pay'
import { isWeixinBrowser } from '@/utils/weixinUa'

/** loading | blocked | pending | error | success */
const state = ref('loading')
const token = ref('')
const openid = ref('')
const order = ref(null)
const errorTitle = ref('支付链接已失效')
const errorMsg = ref('请返回微信小程序重新发起支付')
const countdown = ref(0)
const expired = ref(false)
const paying = ref(false)
const isRecharge = computed(() => order.value?.productName === '账户充值')
const showCombo = computed(() => Number(order.value?.balanceDeductAmount) > 0)
const hasReceipt = computed(() => {
  if (showCombo.value) return true
  if (order.value?.couponName) return true
  if (Number(order.value?.memberDiscountAmount) > 0) return true
  return isRecharge.value && Number(order.value?.giftAmount) > 0
})
const wechatPayAmount = computed(() => {
  const value = order.value?.wechatPayAmount
  if (value === undefined || value === null || value === '') return order.value?.amount
  return value
})
function money(value) {
  const n = Number(value || 0)
  return Number.isFinite(n) ? n.toFixed(2) : '0.00'
}
function sameYuan(a, b) {
  return Math.round(Number(a) * 100) === Math.round(Number(b) * 100)
}
const fallbackText = computed(() => isRecharge.value ? '请返回微信小程序查看余额' : '请返回微信小程序查看订单')
let timer = null

const formatCountdown = computed(() => {
  const m = Math.floor(countdown.value / 60)
  const s = countdown.value % 60
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
})

function showError(title, msg) {
  errorTitle.value = title
  errorMsg.value = msg
  state.value = 'error'
}

// #ifdef H5
// 支付页是独立入口。导航栏在没有历史时会退到 pages.json 首页，这里直接拦住。
onBackPress(() => true)
// #endif

onLoad(async (opts = {}) => {
  // 独立 H5 页不应出现在小程序/App 端；本期只服务微信内 H5 场景
  // #ifndef H5
  state.value = 'blocked'
  return
  // #endif

  // #ifdef H5
  if (!isWeixinBrowser()) {
    state.value = 'blocked'
    return
  }

  // search 里还有本次 token 时，index.html / App.vue 会改写地址并刷新，这次不能查单也不能消费 code
  const pendingSearch = new URLSearchParams(location.search || '')
  if (pendingSearch.get('token') || (pendingSearch.get('code') && pendingSearch.get('state'))) {
    return
  }

  // 只用本次链接上的 token。没有 code 时不读 sessionStorage，否则会命中上一次已过期的支付
  const entry = resolvePayEntry(opts)
  if (!entry.token) {
    sessionStorage.removeItem('h5pay_token')
    showError('链接无效', '未获取到支付信息，请返回微信小程序重新发起支付')
    return
  }
  token.value = entry.token
  sessionStorage.setItem('h5pay_token', entry.token)

  try {
    if (entry.code) {
      const res = await h5Oauth(entry.code)
      openid.value = res.data.openid
      sessionStorage.setItem('h5pay_openid', openid.value)
      cleanOauthQueryFromUrl()
    } else {
      openid.value = sessionStorage.getItem('h5pay_openid') || ''
    }

    if (!openid.value) {
      await redirectToOAuth()
      return
    }

    await loadOrder()
    initWxConfig()
  } catch (e) {
    const msg = e?.msg || ''
    if (msg.includes('超时') || msg.includes('已过期')) {
      showError('订单支付已超时', '请返回客服会话并在输入框发送任意消息，系统将自动为您推送新的支付链接')
    } else {
      showError('加载失败', msg || '订单加载失败，请重试')
    }
  }
  // #endif
})

onUnmounted(() => { if (timer) clearInterval(timer) })

// #ifdef H5
/** 授权 code 只可使用一次，成功换取 openid 后从地址上清除 code/state，避免刷新页面重复消费失败 */
function cleanOauthQueryFromUrl() {
  const hash = location.hash || ''
  const [path, query = ''] = hash.replace(/^#/, '').split('?')
  const params = new URLSearchParams(query)
  params.delete('code')
  params.delete('state')
  const qs = params.toString()
  const newHash = `#${path}${qs ? `?${qs}` : ''}`
  history.replaceState(null, '', `${location.pathname}${newHash}`)
}

/**
 * 解析本次要使用的 payToken。
 * 授权回调的 state、以及链接 ?token= 优先于 hash 里可能残留的旧 token。
 * sessionStorage 只在「带回了 code、但 state 丢了」时兜底，避免无 token 的打开误用过期凭证。
 */
function resolvePayEntry(opts) {
  const search = new URLSearchParams(location.search || '')
  const hashQuery = (location.hash || '').split('?')[1] || ''
  const hashParams = new URLSearchParams(hashQuery)
  const code = opts.code || search.get('code') || hashParams.get('code') || ''
  let urlToken = search.get('token') || ''
  if (!urlToken && code) {
    urlToken = search.get('state') || hashParams.get('state') || ''
  }
  if (!urlToken) {
    urlToken = opts.token || hashParams.get('token') || ''
  }
  const stored = code ? (sessionStorage.getItem('h5pay_token') || '') : ''
  return { token: urlToken || stored, code }
}

/**
 * 轻量 snsapi_base 静默授权。
 * 注意：微信 redirect_uri 不能带 hash，否则回调会丢路由导致白屏；
 * 回调落到 /h5/?code&state，由 index.html 在启动前写进本页路由。
 */
async function redirectToOAuth() {
  try {
    const res = await h5MpAppId()
    const appId = res.data?.appId
    if (!appId) {
      showError('暂无法完成支付', '服务号未配置，请联系客服')
      return
    }
    const redirectUri = encodeURIComponent(`${location.origin}/h5/`)
    const authUrl = `https://open.weixin.qq.com/connect/oauth2/authorize?appid=${appId}`
      + `&redirect_uri=${redirectUri}&response_type=code&scope=snsapi_base`
      + `&state=${encodeURIComponent(token.value)}#wechat_redirect`
    location.href = authUrl
  } catch (e) {
    showError('暂无法完成支付', '授权跳转失败，请重试')
  }
}

async function loadOrder() {
  const res = await h5Order(token.value)
  order.value = res.data
  if (order.value.status !== 'PENDING_PAYMENT') {
    const recharge = order.value.productName === '账户充值'
    if (order.value.status === 'PAID') {
      showError(recharge ? '充值已完成' : '订单已支付', recharge ? '余额已到账，请返回小程序查看' : '该订单已支付成功，无需重复支付')
    } else {
      showError(recharge ? '充值状态已变更' : '订单状态已变更', recharge ? '请返回微信小程序重新发起充值' : '请返回微信小程序查看订单最新状态')
    }
    return
  }
  if (order.value.payDeadline) {
    const deadlineMs = new Date(order.value.payDeadline.replace(' ', 'T')).getTime()
    const remainSec = Math.floor((deadlineMs - Date.now()) / 1000)
    countdown.value = remainSec > 0 ? remainSec : 0
  } else {
    countdown.value = 900
  }
  expired.value = countdown.value <= 0
  if (!expired.value) startCountdown()
  state.value = 'pending'
}

function startCountdown() {
  timer = setInterval(() => {
    countdown.value--
    if (countdown.value <= 0) {
      clearInterval(timer)
      expired.value = true
    }
  }, 1000)
}

let jweixinPromise = null
/** 动态加载微信 JS-SDK，避免全站引入影响非支付页 */
function loadJweixinScript() {
  if (window.wx && window.wx.config) return Promise.resolve()
  if (jweixinPromise) return jweixinPromise
  jweixinPromise = new Promise((resolve, reject) => {
    const script = document.createElement('script')
    script.src = 'https://res.wx.qq.com/open/js/jweixin-1.6.0.js'
    script.onload = resolve
    script.onerror = reject
    document.head.appendChild(script)
  })
  return jweixinPromise
}

/** 用后端签名初始化 wx.config，供 chooseWXPay 使用；signature 的 url 必须与当前页面地址一致（不含 # 及其后内容） */
function initWxConfig() {
  loadJweixinScript()
    .then(() => h5Jsconfig(location.href.split('#')[0]))
    .then((res) => {
      const cfg = res.data
      window.wx.config({
        debug: false,
        appId: cfg.appId,
        timestamp: cfg.timestamp,
        nonceStr: cfg.nonceStr,
        signature: cfg.signature,
        jsApiList: ['chooseWXPay']
      })
      window.wx.error((err) => { console.warn('[h5pay] wx.config error', err) })
    })
    .catch((e) => { console.warn('[h5pay] init wx jssdk failed', e) })
}

/**
 * 直接调微信内置支付。chooseWXPay 不会提交 appId，新版微信会报缺少 appId。
 * paySign 是按 appId 签的，这里必须用预下单返回的同一个 appId。
 */
function payWithWx(payParams) {
  return new Promise((resolve, reject) => {
    const invoke = () => {
      if (!payParams?.appId) {
        reject({ msg: '缺少支付appId，请重新进入支付页' })
        return
      }
      window.WeixinJSBridge.invoke('getBrandWCPayRequest', {
        appId: payParams.appId,
        timeStamp: String(payParams.timeStamp),
        nonceStr: payParams.nonceStr,
        package: payParams.package,
        signType: payParams.signType || 'RSA',
        paySign: payParams.paySign
      }, (res) => {
        const msg = res?.err_msg || ''
        if (msg === 'get_brand_wcpay_request:ok') {
          resolve(res)
        } else if (msg === 'get_brand_wcpay_request:cancel') {
          reject({ errMsg: 'cancel' })
        } else {
          reject({ msg: msg || '支付失败，请重试' })
        }
      })
    }
    if (typeof window.WeixinJSBridge === 'undefined') {
      document.addEventListener('WeixinJSBridgeReady', invoke, { once: true })
    } else {
      invoke()
    }
  })
}

/**
 * 重新打开小程序。订单进订单 tab，充值进钱包。
 * 必须在点击回调里同步跳转。明文 Scheme 要在小程序后台打开：设置 → 隐私与安全 → 明文Scheme拉起此小程序。
 */
function handleBackToMiniProgram() {
  const appId = import.meta.env.VITE_MP_APPID
  if (!appId) {
    uni.showToast({ title: fallbackText.value, icon: 'none' })
    return
  }
  const path = isRecharge.value ? 'pages/wallet/index' : 'pages/order/list'
  const envVersion = import.meta.env.VITE_MP_ENV_VERSION || 'release'
  location.href = `weixin://dl/business/?appid=${appId}&path=${path}&env_version=${envVersion}`
}
// #endif

async function handlePay() {
  if (expired.value || paying.value) return
  paying.value = true
  try {
    const res = await h5Prepay(token.value, openid.value)
    const actualWechat = res.data?.wechatPayAmount
    const actualBalance = res.data?.balanceDeductAmount
    // 预下单时余额可能已经变了，先改展示再拉起微信支付
    if (actualWechat != null && order.value && (
      (order.value.wechatPayAmount != null && !sameYuan(actualWechat, order.value.wechatPayAmount))
      || (order.value.balanceDeductAmount != null && actualBalance != null && !sameYuan(actualBalance, order.value.balanceDeductAmount))
    )) {
      order.value = { ...order.value, wechatPayAmount: actualWechat, balanceDeductAmount: actualBalance }
      uni.showToast({ title: '余额已变动，已按最新金额支付', icon: 'none' })
    }
    // #ifdef H5
    await payWithWx(res.data)
    // #endif
    state.value = 'success'
  } catch (e) {
    if (e && e.code === 4010) {
      showError(isRecharge.value ? '充值已完成' : '订单已支付', isRecharge.value ? '该充值已支付成功，无需重复支付' : '该订单已支付成功，无需重复支付')
    } else if (e && typeof e.msg === 'string' && e.msg.includes('余额已变动')) {
      showError('余额已变动', '请返回小程序重新发起支付')
    } else if (e && e.errMsg && /cancel/i.test(e.errMsg)) {
      // 预下单时已冻结余额，取消微信支付要马上解冻，不能等到订单超时
      try {
        await h5ReleaseCombo(token.value)
        if (order.value) {
          order.value = { ...order.value, balanceDeductAmount: 0, wechatPayAmount: order.value.amount }
        }
        uni.showToast({ title: '已取消支付，余额已解冻', icon: 'none' })
      } catch (releaseError) {
        uni.showToast({ title: releaseError?.msg || '已取消支付，余额解冻失败', icon: 'none' })
      }
    } else {
      uni.showToast({ title: e?.msg || '支付失败，请重试', icon: 'none' })
    }
  } finally {
    paying.value = false
  }
}
</script>

<style lang="scss" scoped>
.h5pay-page {
  min-height: 100vh;
  background: #f1f5f9;
  box-sizing: border-box;
  color: #0f172a;
}

.stage {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 48rpx 32rpx calc(48rpx + env(safe-area-inset-bottom));
  box-sizing: border-box;
}

.sheet {
  width: 100%;
  max-width: 640rpx;
  background: #ffffff;
  border-radius: 24rpx;
  padding: 64rpx 40rpx 48rpx;
  box-sizing: border-box;
  text-align: center;
  box-shadow: 0 8rpx 32rpx rgba(15, 23, 42, 0.06);
}

.sheet-icon { width: 96rpx; height: 96rpx; margin-bottom: 24rpx; }
.sheet-title { display: block; font-size: 36rpx; font-weight: 600; line-height: 1.3; color: #0f172a; }
.sheet-desc { display: block; margin-top: 16rpx; font-size: 28rpx; line-height: 1.6; color: #475569; }
.sheet-desc.hint { margin-top: 24rpx; font-size: 24rpx; color: #64748b; }
.order-no { display: block; margin-top: 16rpx; font-size: 26rpx; color: #64748b; font-variant-numeric: tabular-nums; }

.loading-text { margin-top: 32rpx; font-size: 26rpx; color: #64748b; }

.pending {
  min-height: 100vh;
  padding: 32rpx 32rpx calc(220rpx + env(safe-area-inset-bottom));
  box-sizing: border-box;
}

.status-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  min-height: 64rpx;
  margin-bottom: 24rpx;
}

.status-label { font-size: 32rpx; font-weight: 600; color: #0f172a; }

.count-pill {
  max-width: 420rpx;
  padding: 8rpx 20rpx;
  border-radius: 999rpx;
  background: #fff7ed;
  color: #c2410c;
  font-size: 24rpx;
  line-height: 1.4;
  font-variant-numeric: tabular-nums;

  &.expired { background: #fef2f2; color: #b91c1c; }
}

.pay-card {
  width: 100%;
  max-width: 640rpx;
  box-sizing: border-box;
  background: #ffffff;
  border-radius: 24rpx;
  padding: 48rpx 32rpx 16rpx;
  box-shadow: 0 8rpx 32rpx rgba(15, 23, 42, 0.06);
}

.amount-label { display: block; text-align: center; font-size: 26rpx; color: #64748b; }

.hero-amount {
  display: flex;
  align-items: baseline;
  justify-content: center;
  margin-top: 12rpx;
  color: #0f172a;
  font-variant-numeric: tabular-nums;

  .currency { font-size: 36rpx; font-weight: 600; margin-right: 4rpx; }
  .amount-num { font-size: 80rpx; font-weight: 700; letter-spacing: -1rpx; line-height: 1.1; }
}

.product-name {
  display: block;
  margin-top: 16rpx;
  text-align: center;
  font-size: 28rpx;
  line-height: 1.4;
  color: #475569;
}

.receipt { margin-top: 40rpx; border-top: 1rpx solid #e2e8f0; }

.receipt-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24rpx;
  min-height: 88rpx;
  font-size: 28rpx;
  color: #334155;

  text:first-child {
    flex: 1;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .num { font-variant-numeric: tabular-nums; font-weight: 600; color: #0f172a; }
  .deduct { color: #c2410c; }
}

.dock {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 16rpx 32rpx calc(16rpx + env(safe-area-inset-bottom));
  background: rgba(241, 245, 249, 0.94);
  box-sizing: border-box;
}

.btn-pay {
  height: 96rpx;
  border-radius: 16rpx;
  background: #c2410c;
  color: #ffffff;
  font-size: 32rpx;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12rpx;
  touch-action: manipulation;

  &:active { opacity: 0.88; }
  &.disabled { background: #e2e8f0; color: #64748b; pointer-events: none; }
  &.busy { pointer-events: none; }
}

.sheet .btn-pay { margin-top: 40rpx; }

.btn-spinner {
  width: 32rpx;
  height: 32rpx;
  border: 4rpx solid rgba(255, 255, 255, 0.35);
  border-top-color: #ffffff;
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}

.secure {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8rpx;
  margin-top: 16rpx;
  min-height: 40rpx;
  font-size: 22rpx;
  color: #64748b;
}

.secure-icon { width: 28rpx; height: 28rpx; }

.sk {
  height: 28rpx;
  margin: 0 auto 20rpx;
  border-radius: 8rpx;
  background: #e2e8f0;
  animation: pulse 1.2s ease-in-out infinite;
}
.sk-label { width: 120rpx; }
.sk-amount { width: 240rpx; height: 72rpx; margin-bottom: 28rpx; }
.sk-line { width: 100%; height: 72rpx; margin-bottom: 0; border-radius: 0; background: transparent; border-top: 1rpx solid #e2e8f0; animation: none; }
.sk-line.short { width: 70%; border: 0; height: 28rpx; margin: 24rpx auto 32rpx; background: #e2e8f0; animation: pulse 1.2s ease-in-out infinite; }

@keyframes spin { to { transform: rotate(360deg); } }
@keyframes pulse { 50% { opacity: 0.45; } }

@media (prefers-reduced-motion: reduce) {
  .sk, .btn-spinner { animation: none; }
}
</style>
