package com.sndbx.user.config.client;

import com.sndbx.user.client.KeycloakAdminClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class KeycloakAdminClientConfig {

    @Bean
    KeycloakAdminClient keycloakAdminClient(
            RestClient.Builder baseBuilder,
            OAuth2ClientHttpRequestInterceptor authInterceptor,
            @Value("${app.clients.keycloak-admin.base-url}") String baseUrl,
            @Value("${app.clients.keycloak-admin.connect-timeout}") Duration connectTimeout,
            @Value("${app.clients.keycloak-admin.read-timeout}") Duration readTimeout) {

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(connectTimeout)
                        .build()
        );
        requestFactory.setReadTimeout(readTimeout);

        RestClient restClient = baseBuilder.clone()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .requestInterceptor(authInterceptor)
                .build();

        return HttpServiceProxyFactory
                .builderFor(RestClientAdapter.create(restClient))
                .build()
                .createClient(KeycloakAdminClient.class);
    }
}