package org.example.docmind.observe;

import org.example.docmind.common.ApiCallCounter;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.util.Locale;

/**
 * Phase 14: adds X-Tokens-In, X-Tokens-Out, X-Cost-USD and X-Duration-Ms to every response that used
 * the model. It runs just before the body is written: headers cannot be added after that.
 * X-Cost-USD is what the call would cost on the paid tier (the real cost on the free tier is $0).
 * Streaming responses send their headers before the first chunk, so they do not get these headers.
 */
@ControllerAdvice
public class UsageHeadersAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        var stats = ApiCallCounter.current();
        if (stats != null && stats.calls() > 0) {
            var headers = response.getHeaders();
            headers.set("X-Model-Calls", String.valueOf(stats.calls()));
            headers.set("X-Tokens-In", String.valueOf(stats.tokensIn()));
            headers.set("X-Tokens-Out", String.valueOf(stats.tokensOut()));
            headers.set("X-Cost-USD", String.format(Locale.ROOT, "%.6f", stats.costUsd()));
            headers.set("X-Cost-Actual-USD", "0");
            headers.set("X-Duration-Ms", String.valueOf(stats.elapsedMs()));
        }
        return body;
    }
}
