package com.capstone.findmyitem.auth.controller;

import com.capstone.findmyitem.common.api.ApiResponse;
import com.capstone.findmyitem.common.domain.UserRole;
import com.capstone.findmyitem.common.error.*;
import com.capstone.findmyitem.common.security.*;
import com.capstone.findmyitem.user.domain.User;
import com.capstone.findmyitem.user.repository.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class AuthController {
    private final UserRepository users;
    private final RevokedSessions revoked;
    private final PasswordEncoder passwords;
    private final TokenService tokens;

    public AuthController(UserRepository users, PasswordEncoder passwords, TokenService tokens, RevokedSessions revoked) {
        this.revoked = revoked;
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
    }

    public record Signup(@NotBlank @Email @Size(max=254) String email,
                         @NotBlank @Size(min=8, max=72) String password,
                         @NotBlank @Size(max=60) String nickname) {}
    public record Login(@NotBlank @Email @Size(max=254) String email, @NotBlank String password) {}
    public record Session(String accessToken) {}
    public record Profile(Long userId, String email, String nickname, UserRole role) {
        static Profile of(User u) {
            return new Profile(u.getId(), u.getEmail(), u.getNickname(), u.getRole());
        }
    }

    private void validatePassword(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new BusinessException(ErrorCode.INVALID_INPUT, "비밀번호는 72바이트 이내로 입력해 주세요.");
    }

    @PostMapping("/auth/signup")
    public ApiResponse<Profile> signup(@Valid @RequestBody Signup body) {
        validatePassword(body.password());
        String email = body.email().toLowerCase(Locale.ROOT);
        if (users.existsByEmail(email)) throw new BusinessException(ErrorCode.EMAIL_TAKEN);
        var user = new User(email, passwords.encode(body.password()), body.nickname().strip(), UserRole.USER);
        try {
            return ApiResponse.ok(Profile.of(users.saveAndFlush(user)));
        } catch (DataIntegrityViolationException ex) {
            if (users.existsByEmail(email)) throw new BusinessException(ErrorCode.EMAIL_TAKEN);
            throw ex;
        }
    }

    @PostMapping("/auth/login")
    public ApiResponse<Session> login(@Valid @RequestBody Login body) {
        validatePassword(body.password());
        var user = users.findByEmailAndDeletedAtIsNull(body.email().toLowerCase(Locale.ROOT))
                .filter(User::isActive).filter(u -> passwords.matches(body.password(), u.getPasswordHash()))
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED, "이메일 또는 비밀번호를 확인해 주세요."));
        return ApiResponse.ok(new Session(tokens.issue(user.getId())));
    }

    @PostMapping("/auth/logout")
    public ApiResponse<Boolean> logout(@AuthenticationPrincipal AuthenticatedUser actor) {
        revoked.revoke(actor);
        return ApiResponse.ok(true);
    }

    public record Rename(@NotBlank @Size(max=60) String nickname) {}

    @PatchMapping("/me")
    @org.springframework.transaction.annotation.Transactional
    public ApiResponse<Profile> rename(@AuthenticationPrincipal AuthenticatedUser actor, @Valid @RequestBody Rename body) {
        var user = users.findById(actor.userId()).filter(User::isActive)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        user.rename(body.nickname().strip());
        return ApiResponse.ok(Profile.of(user));
    }

    @GetMapping("/me")
    public ApiResponse<Profile> me(@AuthenticationPrincipal AuthenticatedUser actor) {
        return ApiResponse.ok(Profile.of(users.findById(actor.userId()).filter(User::isActive)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED))));
    }
}
