package com.huseyin.taskhub.auth;

import com.huseyin.taskhub.common.UnauthorizedException;
import com.huseyin.taskhub.user.UserCredentials;
import com.huseyin.taskhub.user.UserResponse;
import com.huseyin.taskhub.user.UserService;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** Not transactional: BCrypt is deliberately slow, so it must not hold a database connection. */
@Service
class AuthService {

    private final UserService userService;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final String unknownUserHash;

    AuthService(UserService userService, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.unknownUserHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    UserResponse register(RegisterRequest request) {
        String passwordHash = passwordEncoder.encode(request.password());
        return userService.createMember(request.username(), request.email(), passwordHash);
    }

    LoginResponse login(LoginRequest request) {
        Optional<UserCredentials> user = userService.findCredentials(request.username());
        // Always run BCrypt, so the response time doesn't reveal whether the username exists.
        String hash = user.map(UserCredentials::passwordHash).orElse(unknownUserHash);
        // BCrypt would match a 72-byte password followed by anything, so over-long input is refused explicitly.
        boolean matches = passwordEncoder.matches(request.password(), hash)
                && request.password().getBytes(StandardCharsets.UTF_8).length <= RegisterRequest.PASSWORD_MAX_BYTES;
        return user.filter(found -> matches)
                .map(jwtService::issue)
                .orElseThrow(() -> new UnauthorizedException("Invalid username or password."));
    }
}
