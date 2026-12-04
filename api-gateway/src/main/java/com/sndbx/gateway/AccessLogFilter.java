package com.sndbx.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AccessLogFilter implements WebFilter {

    private static final Logger log = LoggerFactory.getLogger(AccessLogFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        long start = System.nanoTime();
        return chain.filter(exchange).doFinally(signal -> {
            String path = exchange.getRequest().getPath().value();
            if (path.startsWith("/actuator")) {
                return;
            }
            HttpStatusCode status = exchange.getResponse().getStatusCode();
            int code = status != null ? status.value() : 0;
            long ms = (System.nanoTime() - start) / 1_000_000;
            String method = exchange.getRequest().getMethod().name();
            var event = code >= 500 ? log.atWarn() : log.atInfo();
            event.addKeyValue("http.request.method", method)
                    .addKeyValue("url.path", path)
                    .addKeyValue("http.response.status_code", code)
                    .addKeyValue("event.duration_ms", ms)
                    .log("{} {} -> {} ({} ms)", method, path, code, ms);
        });
    }
}