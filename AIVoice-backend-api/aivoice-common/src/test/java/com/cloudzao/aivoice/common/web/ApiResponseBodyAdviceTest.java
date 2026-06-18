package com.cloudzao.aivoice.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseBodyAdviceTest {

    private final ApiResponseBodyAdvice advice = new ApiResponseBodyAdvice();

    @Test
    void supports_skipsSseEmitter() throws Exception {
        MethodParameter param = new MethodParameter(
                SampleController.class.getDeclaredMethod("stream"), -1);
        assertThat(advice.supports(param, StringHttpMessageConverter.class)).isFalse();
    }

    @Test
    void beforeBodyWrite_wrapsDto() throws Exception {
        MethodParameter param = new MethodParameter(
                SampleController.class.getDeclaredMethod("hello"), -1);
        MockHttpServletResponse servletResponse = new MockHttpServletResponse();
        ServletServerHttpResponse response = new ServletServerHttpResponse(servletResponse);

        MockHttpServletRequest servletRequest = new MockHttpServletRequest("GET", "/api/v1/test");
        Object wrapped = advice.beforeBodyWrite(
                "payload",
                param,
                MediaType.APPLICATION_JSON,
                StringHttpMessageConverter.class,
                new ServletServerHttpRequest(servletRequest),
                response);

        assertThat(wrapped).isInstanceOf(ApiResponse.class);
        ApiResponse<?> api = (ApiResponse<?>) wrapped;
        assertThat(api.code()).isEqualTo(200);
        assertThat(api.message()).isEqualTo(ApiResponse.DEFAULT_SUCCESS_MESSAGE);
        assertThat(api.data()).isEqualTo("payload");
    }

    @Test
    void beforeBodyWrite_skipsAlreadyWrapped() throws Exception {
        MethodParameter param = new MethodParameter(
                SampleController.class.getDeclaredMethod("hello"), -1);
        ApiResponse<String> existing = ApiResponse.success("already");
        MockHttpServletResponse servletResponse = new MockHttpServletResponse();
        ServletServerHttpResponse response = new ServletServerHttpResponse(servletResponse);

        MockHttpServletRequest servletRequest = new MockHttpServletRequest("GET", "/api/v1/test");
        Object result = advice.beforeBodyWrite(
                existing,
                param,
                MediaType.APPLICATION_JSON,
                StringHttpMessageConverter.class,
                new ServletServerHttpRequest(servletRequest),
                response);

        assertThat(result).isSameAs(existing);
    }

    @Test
    void beforeBodyWrite_convertsNoContentToDeleteSuccess() throws Exception {
        MethodParameter param = new MethodParameter(
                SampleController.class.getDeclaredMethod("hello"), -1);
        MockHttpServletResponse servletResponse = new MockHttpServletResponse();
        servletResponse.setStatus(HttpStatus.NO_CONTENT.value());
        ServletServerHttpResponse response = new ServletServerHttpResponse(servletResponse);

        MockHttpServletRequest servletRequest = new MockHttpServletRequest("GET", "/api/v1/test");
        Object wrapped = advice.beforeBodyWrite(
                null,
                param,
                MediaType.APPLICATION_JSON,
                StringHttpMessageConverter.class,
                new ServletServerHttpRequest(servletRequest),
                response);

        assertThat(servletResponse.getStatus()).isEqualTo(200);
        ApiResponse<?> api = (ApiResponse<?>) wrapped;
        assertThat(api.message()).isEqualTo(ApiResponse.DELETE_SUCCESS_MESSAGE);
        assertThat(api.data()).isNull();
    }

    static class SampleController {
        String hello() {
            return "x";
        }

        SseEmitter stream() {
            return new SseEmitter();
        }
    }
}
