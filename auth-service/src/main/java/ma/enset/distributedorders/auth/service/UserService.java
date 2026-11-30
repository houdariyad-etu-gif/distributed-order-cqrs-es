package ma.enset.distributedorders.auth.service;

import ma.enset.distributedorders.auth.domain.Role;
import ma.enset.distributedorders.auth.domain.UserAccount;
import ma.enset.distributedorders.auth.repository.UserAccountRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class UserService {

    private final UserAccountRepository repository;
    private final PasswordEncoder passwordEncoder;
    /** Valid hash of a throwaway value, so unknown emails cost the same as known ones. */
    private final String timingPadHash;

    public UserService(UserAccountRepository repository, PasswordEncoder passwordEncoder) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.timingPadHash = passwordEncoder.encode("timing-attack-pad");
    }

    @Transactional(readOnly = true)
    public Optional<UserAccount> authenticate(String email, String rawPassword) {
        // Always run a full BCrypt comparison, even for an unknown address, so response
        // time does not reveal whether an account exists.
        UserAccount found = repository.findByEmailIgnoreCase(email).orElse(null);
        boolean matches = passwordEncoder.matches(
                rawPassword, found == null ? timingPadHash : found.getPasswordHash());

        if (found == null || !matches || !found.isEnabled()) {
            return Optional.empty();
        }
        return Optional.of(found);
    }

    @Transactional(readOnly = true)
    public Optional<UserAccount> findById(String subject) {
        if (subject == null) {
            return Optional.empty();
        }
        try {
            return repository.findById(UUID.fromString(subject));
        } catch (IllegalArgumentException notAnUuid) {
            return Optional.empty();
        }
    }

    @Transactional
    public UserAccount register(String email, String rawPassword, String fullName,
                                Set<Role> roles) {
        if (repository.findByEmailIgnoreCase(email).isPresent()) {
            throw new IllegalArgumentException("An account already exists for " + email);
        }
        UserAccount user = new UserAccount();
        user.setEmail(email.toLowerCase());
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setFullName(fullName);
        user.setRoles(roles);
        user.setEnabled(true);
        return repository.save(user);
    }
}
