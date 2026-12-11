package com.delta.common.security.handler;

import com.alibaba.fastjson2.JSON;
import com.delta.common.domain.R;
import com.delta.common.security.utils.AuthDebugLog;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class AuthenticationEntryPointImpl implements AuthenticationEntryPoint {
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException e) throws IOException {
        // [调试] 记录 401 的过滤器层原因（不含 token 原文）
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("uri", request.getRequestURI());
        data.put("method", request.getMethod());
        data.put("reason", request.getAttribute(AuthDebugLog.REASON_ATTR));
        data.put("exception", e.getClass().getSimpleName());
        AuthDebugLog.record("B1,B2,B3", "401 from entry point", data);

        response.setStatus(200);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JSON.toJSONString(R.fail(401, "未登录或Token已过期")));
    }
}
