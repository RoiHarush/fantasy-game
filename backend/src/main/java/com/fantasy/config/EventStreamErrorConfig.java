package com.fantasy.config;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class EventStreamErrorConfig implements WebMvcConfigurer, HandlerInterceptor {
    private static final Logger log = LoggerFactory.getLogger(EventStreamErrorConfig.class);

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/error");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // A disconnected SockJS stream can be dispatched to Boot's JSON error controller
        // after headers and events have already gone out. No second body can be written.
        String type = response.getContentType();
        if (request.getDispatcherType() != DispatcherType.ERROR || !response.isCommitted()
                || type == null || !MediaType.TEXT_EVENT_STREAM_VALUE.equalsIgnoreCase(type.split(";", 2)[0].trim())) {
            return true;
        }
        Object cause = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
        log.warn("Committed event stream ended: status={}, cause={}",
                request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE),
                cause instanceof Throwable error ? error.getClass().getName() : "unknown");
        return false;
    }
}
