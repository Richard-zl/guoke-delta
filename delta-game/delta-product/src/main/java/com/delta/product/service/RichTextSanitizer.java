package com.delta.product.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;

/**
 * 商品详情富文本清洗：基于白名单保留常见排版标签，去除 script、事件属性等危险内容。
 */
public final class RichTextSanitizer {

    /** 富文本白名单：在 relaxed 基础上放开 style（对齐、颜色），图片仅允许 http/https */
    private static final Safelist SAFELIST = Safelist.relaxed()
            .addAttributes(":all", "style")
            .addProtocols("img", "src", "http", "https")
            .addProtocols("a", "href", "http", "https", "mailto", "tel");

    private RichTextSanitizer() {
    }

    /**
     * 清洗 HTML；null 原样返回（表示不修改），空白内容返回空串（用于清空详情）。
     */
    public static String sanitize(String html) {
        if (html == null) {
            return null;
        }
        if (html.isBlank()) {
            return "";
        }
        Document.OutputSettings settings = new Document.OutputSettings().prettyPrint(false);
        String clean = Jsoup.clean(html, "", SAFELIST, settings);
        // 仅剩空标签且没有图片时视为空
        boolean hasImage = clean.contains("<img");
        if (!hasImage && Jsoup.parse(clean).text().isBlank()) {
            return "";
        }
        return clean;
    }
}
