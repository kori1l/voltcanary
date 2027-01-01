package com.voltcanary.identity.service;

import com.voltcanary.common.events.identity.UserStatus;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.identity.domain.IdentityFailure;
import com.voltcanary.identity.domain.IdentityPagePolicy;
import com.voltcanary.identity.domain.RefreshToken;
import com.voltcanary.identity.domain.User;
import com.voltcanary.identity.dto.AdminRefreshSessionResponse;
import com.voltcanary.identity.dto.AdminRevokeSessionsResponse;
import com.voltcanary.identity.dto.AdminUpdateUserRoleRequest;
import com.voltcanary.identity.dto.AdminUpdateUserStatusRequest;
import com.voltcanary.identity.dto.AdminUserResponse;
import com.voltcanary.identity.exception.AuthenticationFailedException;
import com.voltcanary.identity.exception.AuthorizationFailedException;
import com.voltcanary.identity.i18n.IdentityMessages;
import com.voltcanary.identity.repository.RefreshTokenRepository;
import com.voltcanary.identity.repository.UserRepository;
import com.voltcanary.identity.security.AuthenticatedUser;
import com.voltcanary.identity.security.JwtService;
import com.voltcanary.identity.security.RefreshTokenService;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@org.springframework.stereotype.Service
@lombok.RequiredArgsConstructor
public class AdminIdentityService {

    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final IdentityLifecycleOutboxService identityLifecycleOutboxService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<AdminUserResponse> listUsers(String authorizationHeader) {
        return listUsers(authorizationHeader, 0, IdentityPagePolicy.DEFAULT_SIZE, "");
    }

    @Transactional(readOnly = true)
    public List<AdminUserResponse> listUsers(
        String authorizationHeader,
        int page,
        int size,
        String search
    ) {
        requireAdmin(authorizationHeader);
        if (page < 0 || size < 1 || size > IdentityPagePolicy.MAX_SIZE) {
            throw IdentityFailure.INVALID_PAGE.because(IdentityMessages.PAGE_OUT_OF_RANGE);
        }
        String pattern =
            "%" +
            search
                .trim()
                .toLowerCase(Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_") +
            "%";
        org.springframework.data.jpa.domain.Specification<User> matching = (root, query, builder) ->
            builder.or(
                builder.like(builder.lower(root.get("email")), pattern, '!'),
                builder.like(builder.lower(root.get("role").as(String.class)), pattern, '!'),
                builder.like(builder.lower(root.get("status").as(String.class)), pattern, '!')
            );
        return userRepository
            .findAll(
                matching,
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"))
            )
            .stream()
            .map(this::toAdminUserResponse)
            .toList();
    }

    @Transactional
    public AdminUserResponse updateUserStatus(
        String authorizationHeader,
        UUID userId,
        AdminUpdateUserStatusRequest request
    ) {
        requireAdmin(authorizationHeader);
        User user = userRepository
            .findById(userId)
            .orElseThrow(() -> new AuthenticationFailedException(IdentityMessages.USER_NOT_FOUND));
        user.setStatus(request.status());
        user.setUpdatedAt(clock.instant());
        if (request.status() != UserStatus.ACTIVE) {
            refreshTokenService.revokeAllForUser(user.getId());
        }
        identityLifecycleOutboxService.enqueueAccountLifecycle(user);
        return toAdminUserResponse(user);
    }

    @Transactional
    public AdminUserResponse deleteUser(String authorizationHeader, UUID userId) {
        requireAdmin(authorizationHeader);
        User user = userRepository
            .findById(userId)
            .orElseThrow(() -> new AuthenticationFailedException(IdentityMessages.USER_NOT_FOUND));
        user.setStatus(UserStatus.DELETED);
        user.setUpdatedAt(clock.instant());
        refreshTokenService.revokeAllForUser(user.getId());
        identityLifecycleOutboxService.enqueueAccountLifecycle(user);
        return toAdminUserResponse(user);
    }

    @Transactional
    public AdminUserResponse updateUserRole(
        String authorizationHeader,
        UUID userId,
        AdminUpdateUserRoleRequest request
    ) {
        requireAdmin(authorizationHeader);
        User user = userRepository
            .findById(userId)
            .orElseThrow(() -> new AuthenticationFailedException(IdentityMessages.USER_NOT_FOUND));
        user.setRole(request.role());
        user.setUpdatedAt(clock.instant());
        refreshTokenService.revokeAllForUser(user.getId());
        return toAdminUserResponse(user);
    }

    @Transactional(readOnly = true)
    public List<AdminRefreshSessionResponse> listUserSessions(
        String authorizationHeader,
        UUID userId
    ) {
        requireAdmin(authorizationHeader);
        if (!userRepository.existsById(userId)) {
            throw new AuthenticationFailedException(IdentityMessages.USER_NOT_FOUND);
        }
        return refreshTokenRepository
            .findByUserId(userId)
            .stream()
            .sorted(Comparator.comparing(RefreshToken::getCreatedAt).reversed())
            .map(this::toAdminRefreshSessionResponse)
            .toList();
    }

    @Transactional
    public AdminRevokeSessionsResponse revokeUserSessions(String authorizationHeader, UUID userId) {
        requireAdmin(authorizationHeader);
        if (!userRepository.existsById(userId)) {
            throw new AuthenticationFailedException(IdentityMessages.USER_NOT_FOUND);
        }
        return new AdminRevokeSessionsResponse(refreshTokenService.revokeAllForUser(userId));
    }

    private void requireAdmin(String authorizationHeader) {
        AuthenticatedUser user = jwtService.parseBearerToken(authorizationHeader);
        User current = userRepository
            .findById(user.id())
            .orElseThrow(() ->
                new AuthenticationFailedException(IdentityMessages.INVALID_ACCESS_TOKEN)
            );
        if (current.getStatus() != UserStatus.ACTIVE) {
            throw new AuthenticationFailedException(IdentityMessages.INVALID_ACCESS_TOKEN);
        }
        if (user.role() != UserRole.ADMIN || current.getRole() != UserRole.ADMIN) {
            throw new AuthorizationFailedException(IdentityMessages.ADMIN_ROLE_REQUIRED);
        }
    }

    private AdminUserResponse toAdminUserResponse(User user) {
        return new AdminUserResponse(
            user.getId(),
            user.getEmail(),
            user.getRole(),
            user.getStatus(),
            user.isEmailVerified(),
            user.getCreatedAt(),
            user.getUpdatedAt()
        );
    }

    private AdminRefreshSessionResponse toAdminRefreshSessionResponse(RefreshToken token) {
        Instant now = clock.instant();
        boolean active = token.getRevokedAt() == null && token.getExpiresAt().isAfter(now);
        return new AdminRefreshSessionResponse(
            token.getId(),
            token.getUser().getId(),
            token.getCreatedAt(),
            token.getExpiresAt(),
            token.getRevokedAt(),
            active
        );
    }
}
