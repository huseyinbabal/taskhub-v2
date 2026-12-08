package com.huseyin.taskhub.user;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.huseyin.taskhub.common.ConflictException;
import java.sql.SQLException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * The race in {@link UserService#createMember}: two requests both pass the existence checks and the unique constraint
 * decides. {@code RegistrationIT} only reaches this path when its threads really collide, so it is pinned here.
 */
class UserServiceTest {

    private final UserRepository users = mock(UserRepository.class);
    private final UserService service = new UserService(users);

    @Test
    void lostUsernameRaceIsAConflict() {
        racesInto("uk_users_username");

        assertThatThrownBy(() -> service.createMember("alice", "alice@example.com", "hash"))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Username is already taken.");
    }

    @Test
    void lostEmailRaceIsAConflict() {
        racesInto("uk_users_email");

        assertThatThrownBy(() -> service.createMember("alice", "alice@example.com", "hash"))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Email is already taken.");
    }

    @Test
    void anyOtherIntegrityViolationIsRethrownUnchanged() {
        DataIntegrityViolationException other = racesInto("some_other_constraint");

        assertThatThrownBy(() -> service.createMember("alice", "alice@example.com", "hash"))
                .isSameAs(other);
    }

    @Test
    void integrityViolationWithoutAConstraintNameIsRethrownUnchanged() {
        DataIntegrityViolationException plain = new DataIntegrityViolationException("value too long");
        when(users.saveAndFlush(any(User.class))).thenThrow(plain);

        assertThatThrownBy(() -> service.createMember("alice", "alice@example.com", "hash"))
                .isSameAs(plain);
    }

    /** Both existence checks pass, then the insert hits the given unique constraint. */
    private DataIntegrityViolationException racesInto(String constraint) {
        DataIntegrityViolationException violation = new DataIntegrityViolationException(
                "duplicate key", new ConstraintViolationException("duplicate key", new SQLException(), constraint));
        when(users.saveAndFlush(any(User.class))).thenThrow(violation);
        return violation;
    }
}
