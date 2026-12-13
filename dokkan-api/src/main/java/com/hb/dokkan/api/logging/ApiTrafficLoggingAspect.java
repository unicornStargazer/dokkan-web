package com.hb.dokkan.api.logging;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 统一记录 API 请求方法、路由、HTTP 状态和处理耗时，不记录请求或响应正文。
 **/
@Slf4j
@Aspect
@Component
public class ApiTrafficLoggingAspect {

    /**
     * 记录 Controller 请求流量，路径使用 Spring 路由模板以避免将动态 ID 写入日志。
     **/
    @Around("within(com.hb.dokkan.api..*) && @within(org.springframework.web.bind.annotation.RestController) "
            + "&& !execution(* com.hb.dokkan.api.data.DokkanDataApi.startSync(..))")
    public Object logApiTraffic(ProceedingJoinPoint joinPoint) throws Throwable {
        ServletRequestAttributes attributes = currentRequestAttributes();
        if (attributes == null) {
            return joinPoint.proceed();
        }
        HttpServletRequest request = attributes.getRequest();
        HttpServletResponse response = attributes.getResponse();
        String method = request.getMethod();
        String path = routePattern(request);
        long startedAt = System.nanoTime();
        try {
            Object result = joinPoint.proceed();
            log.info("API {} {} status={} durationMs={}", method, path,
                    responseStatus(response), elapsedMillis(startedAt));
            return result;
        } catch (Throwable exception) {
            log.warn("API {} {} failed status={} durationMs={} errorType={}", method, path,
                    responseStatus(response), elapsedMillis(startedAt), exception.getClass().getSimpleName());
            throw exception;
        }
    }

    /**
     * 取得当前 Servlet 请求上下文；没有 HTTP 请求时不启用访问日志。
     **/
    private ServletRequestAttributes currentRequestAttributes() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return null;
        }
        return attributes;
    }

    /**
     * 优先记录路由模板，避免把 jobId 等动态路径值写入流量日志。
     **/
    private String routePattern(HttpServletRequest request) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (pattern instanceof String route && !route.isBlank()) {
            return route;
        }
        return request.getRequestURI();
    }

    /**
     * 返回 HTTP 响应状态；请求尚未设置状态时使用 Servlet 默认值。
     **/
    private int responseStatus(HttpServletResponse response) {
        if (response == null) {
            return HttpServletResponse.SC_OK;
        }
        return response.getStatus();
    }

    /**
     * 将单调时钟耗时转换为毫秒。
     **/
    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }
}
