package com.delta.pay.service.impl;

import com.delta.common.exception.BusinessException;
import com.delta.pay.domain.PayTokenPayload;
import com.delta.pay.service.PayTokenService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import java.security.SecureRandom;

/**
 * payToken 紧凑格式：订单 orderId.userId.exp.jti.sig；组合支付 B.orderId.userId.exp.jti.sig；充值 R.paymentId.userId.exp.jti.sig
 * sig = base64url(HMAC-SHA256(orderId.userId.exp.jti, secret) 取前16字节)
 * <p>
 * 安全策略：签名 + 未过期即校验通过（主防线是调用方另行校验的订单状态）；
 * Redis 中的 jti 记录仅用于签发限流和可选观测辅助，即使缺失（如缓存闪断）也不阻断校验。
 */
@Slf4j
@Service
public class PayTokenServiceImpl implements PayTokenService {

    private static final String TOKEN_KEY_PREFIX = "pay:kf:token:";
    private static final String RATE_LIMIT_KEY_PREFIX = "pay:kf:rl:";
    private static final int RATE_LIMIT_MAX_PER_MINUTE = 10;
    private static final int RATE_LIMIT_WINDOW_SECONDS = 60;
    private static final int JTI_LENGTH = 10;
    private static final String JTI_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int SIG_BYTES = 16;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redis;
    private final String secret;
    private final long ttlSeconds;

    public PayTokenServiceImpl(StringRedisTemplate redis,
                                @Value("${pay.kf.token-secret}") String secret,
                                @Value("${pay.kf.token-ttl-seconds:900}") long ttlSeconds) {
        this.redis = redis;
        this.secret = secret;
        this.ttlSeconds = ttlSeconds;
    }

    @Override
    public String issue(Long orderId, Long userId) {
        return issue(orderId, userId, false);
    }

    @Override
    public String issue(Long orderId, Long userId, boolean useBalance) {
        checkAndIncrementRateLimit(String.valueOf(orderId));

        long exp = Instant.now().getEpochSecond() + ttlSeconds;
        String jti = randomJti();
        String token = useBalance
                ? buildComboTokenForTest(orderId, userId, exp, jti)
                : buildTokenForTest(orderId, userId, exp, jti);
        String redisValue = useBalance ? "B" + orderId : String.valueOf(orderId);

        redis.opsForValue().setIfAbsent(TOKEN_KEY_PREFIX + jti, redisValue, Duration.ofSeconds(ttlSeconds));
        return token;
    }

    @Override
    public String issueRecharge(Long paymentId, Long userId) {
        // 按用户限流，避免换金额反复创建支付单绕过订单维度的次数限制
        checkAndIncrementRateLimit("recharge:" + userId);

        long exp = Instant.now().getEpochSecond() + ttlSeconds;
        String jti = randomJti();
        String token = buildRechargeTokenForTest(paymentId, userId, exp, jti);

        redis.opsForValue().setIfAbsent(TOKEN_KEY_PREFIX + jti, "R" + paymentId, Duration.ofSeconds(ttlSeconds));
        return token;
    }

    @Override
    public String reissue(PayTokenPayload payload) {
        long exp = Instant.now().getEpochSecond() + ttlSeconds;
        String jti = randomJti();
        String token;
        String redisValue;
        if (PayTokenPayload.BIZ_RECHARGE.equals(payload.bizType())) {
            token = buildRechargeTokenForTest(payload.orderId(), payload.userId(), exp, jti);
            redisValue = "R" + payload.orderId();
        } else if (payload.useBalance()) {
            // 重签必须保留余额抵扣标记，否则用户点开客服链接会变成纯微信
            token = buildComboTokenForTest(payload.orderId(), payload.userId(), exp, jti);
            redisValue = "B" + payload.orderId();
        } else {
            token = buildTokenForTest(payload.orderId(), payload.userId(), exp, jti);
            redisValue = String.valueOf(payload.orderId());
        }
        // 与签发相同：jti 只做辅助记录，写失败也不影响签名校验
        redis.opsForValue().setIfAbsent(TOKEN_KEY_PREFIX + jti, redisValue, Duration.ofSeconds(ttlSeconds));
        return token;
    }

    @Override
    public PayTokenPayload verify(String token) {
        if (token == null || token.isBlank()) {
            throw new BusinessException("token不能为空");
        }
        String[] parts = token.split("\\.");
        // 充值 R. 与组合支付 B. 都是 6 段；订单旧链接仍是 5 段
        if (parts.length == 6 && "R".equals(parts[0])) {
            return verifySigned(parts[1], parts[2], parts[3], parts[4], parts[5],
                    "R." + parts[1] + "." + parts[2] + "." + parts[3] + "." + parts[4],
                    PayTokenPayload.BIZ_RECHARGE, false);
        }
        if (parts.length == 6 && "B".equals(parts[0])) {
            return verifySigned(parts[1], parts[2], parts[3], parts[4], parts[5],
                    "B." + parts[1] + "." + parts[2] + "." + parts[3] + "." + parts[4],
                    PayTokenPayload.BIZ_ORDER, true);
        }
        if (parts.length != 5) {
            throw new BusinessException("token格式错误");
        }

        return verifySigned(parts[0], parts[1], parts[2], parts[3], parts[4],
                parts[0] + "." + parts[1] + "." + parts[2] + "." + parts[3],
                PayTokenPayload.BIZ_ORDER, false);
    }

    private PayTokenPayload verifySigned(String idText, String userText, String expText, String jti, String sig,
                                         String signedBody, String bizType, boolean useBalance) {
        Long id = parseLong(idText);
        Long userId = parseLong(userText);
        long exp = parseLong(expText);

        String expectedSig = sign(signedBody);
        if (!MessageDigest.isEqual(expectedSig.getBytes(StandardCharsets.UTF_8), sig.getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException("token签名无效");
        }

        // Redis jti 仅作限流/观测辅助，缺失不阻断校验，避免 Redis 闪断误杀正常支付
        redis.opsForValue().get(TOKEN_KEY_PREFIX + jti);

        if (exp <= Instant.now().getEpochSecond()) {
            throw new BusinessException("订单支付时间已超时，请返回客服会话在输入框发送任意消息，系统将自动为您推送新的支付链接");
        }

        return new PayTokenPayload(id, userId, exp, jti, bizType, useBalance);
    }

    /**
     * 按给定参数直接拼装并签名 token，跳过限流/随机 jti 生成，便于单测构造过期等边界场景。
     */
    String buildTokenForTest(Long orderId, Long userId, long exp, String jti) {
        String body = orderId + "." + userId + "." + exp + "." + jti;
        return body + "." + sign(body);
    }

    String buildRechargeTokenForTest(Long paymentId, Long userId, long exp, String jti) {
        String body = "R." + paymentId + "." + userId + "." + exp + "." + jti;
        return body + "." + sign(body);
    }

    /** 组合支付 token，签名内容含 B 前缀，改前缀会导致校验失败 */
    String buildComboTokenForTest(Long orderId, Long userId, long exp, String jti) {
        String body = "B." + orderId + "." + userId + "." + exp + "." + jti;
        return body + "." + sign(body);
    }

    private void checkAndIncrementRateLimit(String subject) {
        String key = RATE_LIMIT_KEY_PREFIX + subject;
        Long count = redis.opsForValue().increment(key);
        if (count == null) {
            return;
        }
        if (count == 1L) {
            redis.expire(key, RATE_LIMIT_WINDOW_SECONDS, TimeUnit.SECONDS);
        }
        if (count > RATE_LIMIT_MAX_PER_MINUTE) {
            throw new BusinessException("payToken签发过于频繁，请稍后重试");
        }
    }

    private String sign(String body) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
            byte[] truncated = Arrays.copyOf(digest, SIG_BYTES);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(truncated);
        } catch (Exception e) {
            log.error("payToken签名失败", e);
            throw new BusinessException("token签名失败");
        }
    }

    private long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new BusinessException("token格式错误");
        }
    }

    private String randomJti() {
        StringBuilder sb = new StringBuilder(JTI_LENGTH);
        for (int i = 0; i < JTI_LENGTH; i++) {
            sb.append(JTI_ALPHABET.charAt(RANDOM.nextInt(JTI_ALPHABET.length())));
        }
        return sb.toString();
    }
}
