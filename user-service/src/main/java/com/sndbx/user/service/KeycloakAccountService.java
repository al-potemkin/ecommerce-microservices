package com.sndbx.user.service;

import com.sndbx.user.client.KeycloakAdminClient;
import com.sndbx.user.exception.EmailAlreadyUsedException;
import com.sndbx.user.exception.IdentityProviderException;
import com.sndbx.user.exception.InvalidEmailException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientResponseException;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class KeycloakAccountService {

    private final KeycloakAdminClient client;

    /**
     * Changes the user's email in Keycloak and returns the effective email.
     * Does nothing when Keycloak already has the same address (compared ignoring case).
     */
    public String changeEmail(UUID userId, String email) {
        try {
            Map<String, Object> user = client.getUser(userId);
            if (user.get("email") instanceof String currentEmail && currentEmail.equalsIgnoreCase(email)) {
                return currentEmail;
            }
            // PUT replaces the whole user, so send back everything we received with the new email
            Map<String, Object> updated = new HashMap<>(user);
            updated.put("email", email);
            client.updateUser(userId, updated);
            return email.toLowerCase(Locale.ROOT);
        } catch (HttpClientErrorException.Conflict e) {
            throw new EmailAlreadyUsedException();
        } catch (HttpClientErrorException.BadRequest e) {
            log.warn("Keycloak rejected the email for user {}: {}", userId, e.getResponseBodyAsString());
            throw new InvalidEmailException();
        } catch (RestClientResponseException e) {
            log.error("Keycloak Admin API returned {} for user {}: {}",
                    e.getStatusCode().value(), userId, e.getResponseBodyAsString());
            throw new IdentityProviderException("Identity provider returned an unexpected response");
        }
    }
}
