package com.fantasy.config;

import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

class EventStreamErrorConfigTest {
    @Test
    void onlyStopsErrorDispatchForCommittedEventStreams() {
        var guard = new EventStreamErrorConfig();
        var request = new MockHttpServletRequest("GET", "/error");
        var response = new MockHttpServletResponse();
        response.setContentType("text/event-stream;charset=UTF-8");
        request.setDispatcherType(DispatcherType.ERROR);
        assertTrue(guard.preHandle(request, response, this));
        response.setCommitted(true);
        assertFalse(guard.preHandle(request, response, this));
        request.setDispatcherType(DispatcherType.ASYNC);
        assertTrue(guard.preHandle(request, response, this));
        request.setDispatcherType(DispatcherType.ERROR);
        var json = new MockHttpServletResponse();
        json.setContentType("application/json");
        json.setCommitted(true);
        assertTrue(guard.preHandle(request, json, this));
    }
}
