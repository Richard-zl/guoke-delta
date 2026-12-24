package com.delta.pay.service.impl;

import com.delta.common.exception.BusinessException;
import com.delta.pay.domain.PayTokenPayload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PayTokenServiceImplTest {

    @Mock
    StringRedisTemplate redis;
    @Mock
    ValueOperations<String, String> valueOps;

    PayTokenServiceImpl service;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(valueOps);
        service = new PayTokenServiceImpl(redis, "test-secret-key-32bytes!!!!!!", 900);
    }

    @Test
    void issue_then_verify_roundTrip() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        String token = service.issue(1001L, 2002L);
        assertTrue(token.split("\\.").length == 5);
        assertTrue(token.length() < 120);
        PayTokenPayload p = service.verify(token);
        assertEquals(1001L, p.orderId());
        assertEquals(2002L, p.userId());
        assertEquals(PayTokenPayload.BIZ_ORDER, p.bizType());
        assertFalse(p.useBalance());
    }

    @Test
    void issueCombo_then_verify_roundTrip() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        String token = service.issue(1001L, 2002L, true);
        assertTrue(token.startsWith("B."));
        assertEquals(6, token.split("\\.").length);
        PayTokenPayload p = service.verify(token);
        assertEquals(1001L, p.orderId());
        assertEquals(2002L, p.userId());
        assertEquals(PayTokenPayload.BIZ_ORDER, p.bizType());
        assertTrue(p.useBalance());
    }

    @Test
    void verify_tamperedComboPrefix_throws() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        String token = service.issue(1001L, 2002L, true);
        String bad = "X" + token.substring(1);
        assertThrows(BusinessException.class, () -> service.verify(bad));
    }

    @Test
    void issueRecharge_then_verify_roundTrip() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        String token = service.issueRecharge(88L, 2002L);
        assertTrue(token.startsWith("R."));
        assertEquals(6, token.split("\\.").length);
        assertTrue(token.length() < 120);
        PayTokenPayload p = service.verify(token);
        assertEquals(88L, p.orderId());
        assertEquals(2002L, p.userId());
        assertEquals(PayTokenPayload.BIZ_RECHARGE, p.bizType());
    }

    @Test
    void verify_tamperedSig_throws() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        String token = service.issue(1L, 2L);
        String bad = token.substring(0, token.length() - 2) + "aa";
        assertThrows(BusinessException.class, () -> service.verify(bad));
    }

    @Test
    void verify_expired_throws() {
        String token = service.buildTokenForTest(1L, 2L, Instant.now().getEpochSecond() - 10, "abcdefgh");
        assertThrows(BusinessException.class, () -> service.verify(token));
    }

    @Test
    void reissue_extendsExpiry() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        String token = service.buildTokenForTest(1L, 2L, Instant.now().getEpochSecond() + 5, "abcdefghij");
        PayTokenPayload old = service.verify(token);
        String renewed = service.reissue(old);
        PayTokenPayload fresh = service.verify(renewed);
        assertEquals(old.orderId(), fresh.orderId());
        assertEquals(old.userId(), fresh.userId());
        assertTrue(fresh.exp() > old.exp());
        assertFalse(fresh.useBalance());
    }

    @Test
    void reissue_keepsUseBalance() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any())).thenReturn(true);
        String token = service.issue(9L, 8L, true);
        PayTokenPayload old = service.verify(token);
        String renewed = service.reissue(old);
        PayTokenPayload fresh = service.verify(renewed);
        assertTrue(fresh.useBalance());
        assertEquals(old.orderId(), fresh.orderId());
        assertTrue(renewed.startsWith("B."));
    }
}
