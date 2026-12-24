/**
 * 富文本展示适配工具：为小程序 <rich-text> 内的图片和表格注入自适应样式
 */

function appendStyle(tag, extraStyle) {
  if (/style\s*=\s*["'][^"']*["']/i.test(tag)) {
    return tag.replace(/style\s*=\s*(["'])([^"']*)\1/i, (_, quote, existing) => {
      const trimmed = existing.trim()
      const sep = trimmed && !trimmed.endsWith(';') ? ';' : ''
      return `style=${quote}${trimmed}${sep}${extraStyle}${quote}`
    })
  }
  return tag.replace(/(\s*\/?>)$/, ` style="${extraStyle}"$1`)
}

/**
 * 格式化富文本 HTML，适配小程序屏幕宽度
 * @param {string} html 原始富文本 HTML
 * @returns {string} 处理后的 HTML
 */
export function formatRichText(html) {
  if (!html || typeof html !== 'string') return ''
  const trimmed = html.trim()
  if (!trimmed) return ''

  return trimmed
    .replace(/<img\b[^>]*>/gi, (tag) =>
      appendStyle(tag, 'max-width:100%;height:auto;display:block;')
    )
    .replace(/<table\b[^>]*>/gi, (tag) =>
      appendStyle(tag, 'max-width:100%;')
    )
}
