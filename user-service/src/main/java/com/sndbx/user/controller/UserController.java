package com.sndbx.user.controller;

import com.sndbx.user.controller.openapi.UserApi;
import com.sndbx.user.dto.request.AddressRequest;
import com.sndbx.user.dto.request.UpdateProfileRequest;
import com.sndbx.user.dto.response.AddressResponse;
import com.sndbx.user.dto.response.ProfileResponse;
import com.sndbx.user.mapper.UserProfileMapper;
import com.sndbx.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users/me")
@RequiredArgsConstructor
public class UserController implements UserApi {

    private final UserService service;
    private final UserProfileMapper mapper;

    @Override
    public ProfileResponse getUserProfile(Jwt jwt) {
        return mapper.toResponse(service.getProfile(jwt));
    }

    @Override
    public ProfileResponse updateUserProfile(Jwt jwt, UpdateProfileRequest request) {
        return mapper.toResponse(service.updateProfile(jwt, request));
    }

    @Override
    public AddressResponse getAddress(Jwt jwt) {
        return mapper.toResponse(service.getProfile(jwt)).address();
    }

    @Override
    public AddressResponse updateAddress(Jwt jwt, AddressRequest request) {
        return mapper.toResponse(service.updateAddress(jwt, request)).address();
    }
}