package com.sndbx.order.exception.client;

import org.springframework.web.client.RestClientResponseException;

@FunctionalInterface
public interface UpstreamErrorMapper {

    RuntimeException map(String dependency, RestClientResponseException ex);
}