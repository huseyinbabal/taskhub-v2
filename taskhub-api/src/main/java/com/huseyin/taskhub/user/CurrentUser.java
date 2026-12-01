package com.huseyin.taskhub.user;

import java.util.List;
import org.springframework.security.oauth2.jwt.Jwt;

/** The caller, as described by a verified access token. */
public record CurrentUser(Long id, boolean isAdmin) {

    public static CurrentUser from(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList("roles");
        return new CurrentUser(Long.valueOf(jwt.getSubject()), roles != null && roles.contains(Role.ADMIN.name()));
    }
}
