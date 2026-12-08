package com.sndbx.user.mapper;

import com.sndbx.user.dto.request.UpdateProfileRequest;
import com.sndbx.user.dto.response.ProfileResponse;
import com.sndbx.user.entity.UserProfile;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

@Mapper(componentModel = "spring")
public interface UserProfileMapper {

    ProfileResponse toResponse(UserProfile profile, String email);

    @Mapping(target = "address", ignore = true)
    void update(UpdateProfileRequest request, @MappingTarget UserProfile profile);
}
