package com.sndbx.user.client;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PutExchange;

import java.util.Map;
import java.util.UUID;

@HttpExchange
public interface KeycloakAdminClient {

    @GetExchange("/users/{id}")
    Map<String, Object> getUser(@PathVariable("id") UUID id);

    @PutExchange("/users/{id}")
    void updateUser(@PathVariable("id") UUID id, @RequestBody Map<String, Object> user);
}
