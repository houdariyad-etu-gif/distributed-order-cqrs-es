package ma.enset.distributedorders.auth.bootstrap;

import ma.enset.distributedorders.auth.domain.Role;
import ma.enset.distributedorders.auth.repository.UserAccountRepository;
import ma.enset.distributedorders.auth.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Seeds two accounts so the SPA can be demonstrated without first building an admin UI.
 * Guarded by app.bootstrap.enabled so it is trivially off outside the demo.
 */
@Component
@ConditionalOnProperty(name = "app.bootstrap.enabled", havingValue = "true", matchIfMissing = true)
public class DemoDataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataInitializer.class);

    private final UserService userService;
    private final UserAccountRepository repository;

    public DemoDataInitializer(UserService userService, UserAccountRepository repository) {
        this.userService = userService;
        this.repository = repository;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (repository.count() > 0) {
            log.debug("User accounts already present, skipping demo bootstrap");
            return;
        }
        userService.register("admin@dos.ma", "admin123", "System Administrator", Set.of(Role.ADMIN, Role.USER));
        userService.register("customer@dos.ma", "customer123", "Demo Customer", Set.of(Role.USER));
        log.warn("Created demo accounts admin@dos.ma/admin123 and customer@dos.ma/customer123. "
                + "Remove app.bootstrap.enabled before any real deployment.");
    }
}
