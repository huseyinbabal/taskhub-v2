package com.huseyin.taskhub.user;

import com.huseyin.taskhub.common.ConflictException;
import com.huseyin.taskhub.common.NotFoundException;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private static final String USERNAME_TAKEN = "Username is already taken.";
    private static final String EMAIL_TAKEN = "Email is already taken.";

    private final UserRepository users;

    UserService(UserRepository users) {
        this.users = users;
    }

    /** Creates a {@link Role#MEMBER}. Username and email must already be lower-case. */
    @Transactional
    public UserResponse createMember(String username, String email, String passwordHash) {
        if (users.existsByUsername(username)) {
            throw new ConflictException(USERNAME_TAKEN);
        }
        if (users.existsByEmail(email)) {
            throw new ConflictException(EMAIL_TAKEN);
        }
        try {
            return UserResponse.from(users.saveAndFlush(new User(username, email, passwordHash, Role.MEMBER)));
        } catch (DataIntegrityViolationException ex) {
            // Two concurrent requests can both pass the checks above. The unique constraints decide.
            throw asConflict(ex);
        }
    }

    @Transactional(readOnly = true)
    public UserResponse get(Long id) {
        return users.findById(id).map(UserResponse::from).orElseThrow(() -> new NotFoundException("User not found."));
    }

    @Transactional(readOnly = true)
    public boolean exists(Long id) {
        return users.existsById(id);
    }

    /** For the login check only. The username must already be lower-case. */
    @Transactional(readOnly = true)
    public Optional<UserCredentials> findCredentials(String username) {
        return users.findByUsername(username).map(UserCredentials::from);
    }

    private static RuntimeException asConflict(DataIntegrityViolationException ex) {
        if (ex.getCause() instanceof ConstraintViolationException violation) {
            if ("uk_users_username".equals(violation.getConstraintName())) {
                return new ConflictException(USERNAME_TAKEN);
            }
            if ("uk_users_email".equals(violation.getConstraintName())) {
                return new ConflictException(EMAIL_TAKEN);
            }
        }
        return ex;
    }
}
