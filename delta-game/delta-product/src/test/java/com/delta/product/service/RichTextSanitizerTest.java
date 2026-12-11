package com.delta.product.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RichTextSanitizerTest {

    @Test
    void removesScriptAndEventHandlers() {
        String clean = RichTextSanitizer.sanitize(
                "<p onclick=\"x()\">hi</p><script>alert(1)</script><img src=\"https://a.com/1.png\" onerror=\"x()\">");
        assertFalse(clean.contains("script"));
        assertFalse(clean.contains("onclick"));
        assertFalse(clean.contains("onerror"));
        assertTrue(clean.contains("<img"));
        assertTrue(clean.contains("hi"));
    }

    @Test
    void keepsStyleAndRejectsJavascriptLinks() {
        String clean = RichTextSanitizer.sanitize(
                "<p style=\"text-align:center\"><a href=\"javascript:alert(1)\">x</a></p>");
        assertTrue(clean.contains("text-align:center"));
        assertFalse(clean.contains("javascript:"));
    }

    @Test
    void nullStaysNullAndBlankBecomesEmpty() {
        assertNull(RichTextSanitizer.sanitize(null));
        assertEquals("", RichTextSanitizer.sanitize("  "));
        assertEquals("", RichTextSanitizer.sanitize("<p><br></p>"));
    }
}
