package com.handymanhub.identity.config;

import com.handymanhub.identity.User;
import com.handymanhub.identity.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
public class AdminAccountSeeder {

    @Bean
    public CommandLineRunner seedAdmin(
            UserRepository userRepo,
            PasswordEncoder passwordEncoder,
            @Value("${app.seed.admin-email:}") String adminEmail,
            @Value("${app.seed.admin-password:}") String adminPassword) {
        return args -> {
            if (userRepo.count() > 0) return;

            // The admin account is only created from credentials supplied through
            // the environment (ADMIN_EMAIL / ADMIN_PASSWORD). The source is public,
            // so a hardcoded admin password is an admin account anyone can use.
            if (!adminEmail.isBlank() && !adminPassword.isBlank()) {
                User admin = new User();
                admin.setName("Admin");
                admin.setEmail(adminEmail);
                admin.setPassword(passwordEncoder.encode(adminPassword));
                admin.setRole(User.Role.ADMIN);
                userRepo.save(admin);
            }
        };
    }
}
