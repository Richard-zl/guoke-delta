import { ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { useSiteStore } from '@/store/site'

/**
 * 审核期页面守卫（占位模式）
 * - 默认拦截，配置确认非审核期后才放行
 * - failClosed: true 时，配置拉取失败也按审核期处理，防止审核员在接口异常时看到功能页
 *   （员工端等无需严格拦截的页面保持默认，避免接口抖动时误伤）
 */
export function useAuditPageGuard(options = {}) {
  const { navTitle = '功能筹备中', failClosed = false } = options

  const pageBlocked = ref(true)

  /** 同步审核状态，返回 true 表示当前应展示占位、不加载真实内容 */
  async function resolveAuditState() {
    const siteStore = useSiteStore()
    if (!siteStore.configLoaded) {
      await siteStore.fetchSiteConfig()
    }
    const failedAndClosed = failClosed && siteStore.configFailed
    pageBlocked.value = siteStore.isUnderReview || failedAndClosed
    if (pageBlocked.value && navTitle) {
      uni.setNavigationBarTitle({ title: navTitle })
    }
    return pageBlocked.value
  }

  onLoad(resolveAuditState)
  onShow(resolveAuditState)

  return { pageBlocked, resolveAuditState }
}
