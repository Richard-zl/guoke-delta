package com.delta.common.security.utils;

import com.alibaba.fastjson2.JSON;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * [调试] 记录过滤器层 401 的原因（不记录 token 原文）
 * 定位完成后删除本类以及 JwtAuthenticationFilter / AuthenticationEntryPointImpl 中的调用
 */
@Slf4j
public final class AuthDebugLog {
    /** request attribute 名称：过滤器写入原因，entry point 读取 */
    public static final String REASON_ATTR = "authDebugReason";
    private static final String SESSION_ID = "e90d0f";
    /** 本机运行后端时写入此文件；服务器上写入失败会被忽略，日志仍通过 slf4j 输出到 logs/delta-game.log */
    private static final Path DEBUG_FILE = Paths.get("/Users/richard_x/Documents/XZL_Project/guoke_delta/Delta_modifyed/.cursor/debug-e90d0f.log");

    private AuthDebugLog() {
    }

    /** 过滤器中标记本次请求的鉴权结果 */
    public static void mark(HttpServletRequest request, String reason) {
        request.setAttribute(REASON_ATTR, reason);
    }

    /** 输出一条调试记录 */
    public static void record(String hypothesisId, String message, Map<String, Object> data) {
        log.warn("[AUTH-DEBUG] hypothesis={} {} {}", hypothesisId, message, JSON.toJSONString(data));
        try {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("sessionId", SESSION_ID);
            entry.put("runId", "backend-pre-fix");
            entry.put("hypothesisId", hypothesisId);
            entry.put("location", "backend");
            entry.put("message", message);
            entry.put("data", data);
            entry.put("timestamp", System.currentTimeMillis());
            Files.writeString(DEBUG_FILE, JSON.toJSONString(entry) + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {
            // 非本机环境写文件失败时忽略
        }
    }
}
