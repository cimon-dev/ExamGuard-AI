package com.examguard.config;

import com.examguard.modules.roles.entity.RoleEntity;
import com.examguard.modules.roles.repository.RoleRepository;
import com.examguard.modules.users.entity.UserEntity;
import com.examguard.modules.users.entity.UserProfileEntity;
import com.examguard.modules.users.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Component
public class BootstrapAdminRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminRunner.class);

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.bootstrap-admin.enabled:true}")
    private boolean enabled;

    @Value("${app.bootstrap-admin.username:admin}")
    private String username;

    @Value("${app.bootstrap-admin.email:admin@examguard.local}")
    private String email;

    @Value("${app.bootstrap-admin.password:Admin@123456}")
    private String password;

    @Value("${app.bootstrap-admin.full-name:Quản trị hệ thống}")
    private String fullName;

    public BootstrapAdminRunner(
            UserRepository userRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!enabled) return;
        if (userRepository.existsByUsernameIgnoreCase(username)) return;

        RoleEntity adminRole = roleRepository.findByCode("ADMIN").orElse(null);
        if (adminRole == null) return;

        Instant now = Instant.now();
        UserEntity admin = new UserEntity();
        admin.setId(UUID.randomUUID());
        admin.setUsername(username);
        admin.setEmail(email);
        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setStatus("ACTIVE");
        admin.setCreatedAt(now);
        admin.setUpdatedAt(now);
        admin.setRoles(Set.of(adminRole));

        UserProfileEntity profile = new UserProfileEntity();
        profile.setUser(admin);
        profile.setFullName(fullName);
        profile.setStudentOrStaffCode("ADMIN-001");
        profile.setLocale("vi");
        profile.setUpdatedAt(now);
        admin.setProfile(profile);

        userRepository.save(admin);
        log.info("Bootstrapped initial ADMIN user [username={}]", username);
    }
}

