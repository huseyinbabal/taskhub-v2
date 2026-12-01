package com.huseyin.taskhub.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class SecurityConfigTest {

    @Test
    void rolesClaimBecomesRoleAuthorities() {
        Jwt jwt = Jwt.withTokenValue("t")
                .header("alg", "HS256")
                .subject("1")
                .claim("roles", List.of("ADMIN"))
                .claim("scope", "MEMBER")
                .build();

        assertThat(SecurityConfig.rolesFromClaim().convert(jwt).getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .contains("ROLE_ADMIN")
                .doesNotContain("SCOPE_MEMBER", "ROLE_MEMBER");
    }
}
