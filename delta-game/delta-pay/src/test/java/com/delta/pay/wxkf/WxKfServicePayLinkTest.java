package com.delta.pay.wxkf;

import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class WxKfServicePayLinkTest {

    @Test
    void buildPayLink_hasNoHashSoWechatKeepsToken() {
        String token = "1001.2002.1893456000.abcdefghij.sigvalue";
        String link = WxKfService.buildPayLink("https://guokegames.online/h5/#/pages/order/h5pay", token);

        assertEquals("https://guokegames.online/api/pay/h5/open?token=" + token, link);
        assertFalse(link.contains("#"));
        String queryToken = link.substring(link.indexOf("token=") + 6);
        assertEquals(token, URLDecoder.decode(queryToken, StandardCharsets.UTF_8));
    }

    @Test
    void h5HashBase_matchesPublishedPayPage() {
        assertEquals(
                "https://guokegames.online/h5/#/pages/order/h5pay",
                WxKfService.h5HashBase("https://guokegames.online/h5/#/pages/order/h5pay"));
    }
}
