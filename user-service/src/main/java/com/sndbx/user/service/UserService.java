package com.sndbx.user.service;

import com.sndbx.common.exception.data.ApiProblem;
import com.sndbx.user.dto.request.AddressRequest;
import com.sndbx.user.dto.request.UpdateProfileRequest;
import com.sndbx.user.dto.response.ProfileResponse;
import com.sndbx.user.entity.UserAddress;
import com.sndbx.user.entity.UserProfile;
import com.sndbx.user.exception.InvalidAddressException;
import com.sndbx.user.mapper.UserAddressMapper;
import com.sndbx.user.mapper.UserProfileMapper;
import com.sndbx.user.repository.UserProfileRepository;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.util.Strings;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserProfileRepository repository;
    private final UserProfileMapper userProfileMapper;
    private final UserAddressMapper addressMapper;
    private final KeycloakAccountService keycloakAccountService;

    @Transactional(readOnly = true)
    public ProfileResponse getProfile(Jwt jwt) {
        UserProfile profile = findOrBuildProfile(jwt);
        String email = jwt.getClaimAsString("email");
        return userProfileMapper.toResponse(profile, email);
    }

    @Transactional
    public ProfileResponse updateProfile(Jwt jwt, UpdateProfileRequest request) {
        UserProfile profile = findOrBuildProfile(jwt);
        String email = resolveEmail(jwt, request.email());

        userProfileMapper.update(request, profile);
        if (request.address() != null) {
            applyAddress(profile, request.address(), "address.");
        }
        return userProfileMapper.toResponse(repository.save(profile), email);
    }

    private String resolveEmail(Jwt jwt, String requestEmail) {
        return requestEmail == null || requestEmail.isBlank()
                ? jwt.getClaimAsString("email")
                : keycloakAccountService.changeEmail(UUID.fromString(jwt.getSubject()), requestEmail.trim());
    }

    @Transactional
    public ProfileResponse updateAddress(Jwt jwt, AddressRequest request) {
        UserProfile profile = findOrBuildProfile(jwt);
        String email = jwt.getClaimAsString("email");

        applyAddress(profile, request, Strings.EMPTY);
        return userProfileMapper.toResponse(repository.save(profile), email);
    }

    private UserProfile findOrBuildProfile(Jwt jwt) {
        UUID id = UUID.fromString(jwt.getSubject());
        return repository.findById(id).orElseGet(
                () -> UserProfile.builder()
                        .id(id)
                        .build()
        );
    }

    private void applyAddress(UserProfile profile, AddressRequest request, String fieldPrefix) {
        UserAddress address = profile.getAddress();
        if (address == null) {
            address = new UserAddress();
            address.setProfile(profile);
            profile.setAddress(address);
        }
        addressMapper.update(request, address);
        validate(address, fieldPrefix);
    }

    private void validate(UserAddress address, String fieldPrefix) {
        boolean hasPostalCode = address.getPostalCode() != null;
        List<ApiProblem.FieldError> errors = new ArrayList<>();
        if (address.getCity() == null && (address.getAddressLine() != null || hasPostalCode)) {
            errors.add(new ApiProblem.FieldError(fieldPrefix + "city", "City is required"));
        }
        if (address.getAddressLine() == null && (address.getCity() != null || hasPostalCode)) {
            errors.add(new ApiProblem.FieldError(fieldPrefix + "addressLine", "Address line is required"));
        }
        if (!errors.isEmpty()) {
            throw new InvalidAddressException("Address is incomplete", errors);
        }
    }
}