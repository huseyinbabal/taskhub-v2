package com.huseyin.taskhub.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RegisterRequestTest {

    @Test
    void toStringMasksThePassword() {
        RegisterRequest request = new RegisterRequest("alice", "alice@example.com", "correct-horse-battery");

        assertThat(request.toString()).contains("alice").doesNotContain("correct-horse-battery");
    }
}
