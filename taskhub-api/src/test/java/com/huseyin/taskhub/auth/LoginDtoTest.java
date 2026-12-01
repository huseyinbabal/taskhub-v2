package com.huseyin.taskhub.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.huseyin.taskhub.user.Role;
import com.huseyin.taskhub.user.UserCredentials;
import org.junit.jupiter.api.Test;

/** Records print every component by default, so the ones that carry secrets must mask them. */
class LoginDtoTest {

    @Test
    void toStringMasksSecrets() {
        assertThat(new LoginRequest("alice", "s3cret-value").toString()).doesNotContain("s3cret-value");
        assertThat(new LoginResponse("s3cret-value", "Bearer", 3600).toString()).doesNotContain("s3cret-value");
        assertThat(new UserCredentials(1L, "alice", Role.MEMBER, "s3cret-value").toString())
                .doesNotContain("s3cret-value");
    }
}
