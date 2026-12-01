package com.huseyin.taskhub.auth;

import com.huseyin.taskhub.user.UserResponse;
import com.huseyin.taskhub.user.UserService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
class AuthService {

    private final UserService userService;
    private final PasswordEncoder passwordEncoder;

    AuthService(UserService userService, PasswordEncoder passwordEncoder) {
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
    }

    /** Not transactional: BCrypt is deliberately slow, so it must not hold a database connection. */
    UserResponse register(RegisterRequest request) {
        String passwordHash = passwordEncoder.encode(request.password());
        return userService.createMember(request.username(), request.email(), passwordHash);
    }
}
