package com.handymanhub.config;

import com.handymanhub.model.Customer;
import com.handymanhub.model.User;
import com.handymanhub.repository.CustomerRepository;
import com.handymanhub.repository.SkillRepository;
import com.handymanhub.repository.UserRepository;
import com.handymanhub.repository.WorkerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DataInitializerTest {

    @Mock UserRepository userRepo;
    @Mock CustomerRepository customerRepo;
    @Mock WorkerRepository workerRepo;
    @Mock SkillRepository skillRepo;
    @Mock PasswordEncoder encoder;

    private List<User> savedUsers(String adminEmail, String adminPassword) throws Exception {
        when(userRepo.count()).thenReturn(0L);
        lenient().when(encoder.encode(any())).thenAnswer(inv -> "hashed:" + inv.getArgument(0));

        new DataInitializer()
                .seedData(userRepo, customerRepo, workerRepo, skillRepo, encoder, adminEmail, adminPassword)
                .run();

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepo, atLeast(0)).save(captor.capture());
        return captor.getAllValues();
    }

    // The source is public: a seeded admin with a hardcoded password is an
    // admin account anyone can log into.
    @Test
    void doesNotSeedAdminWhenNoCredentialsConfigured() throws Exception {
        List<User> users = savedUsers("", "");

        assertTrue(users.stream().noneMatch(u -> u.getRole() == User.Role.ADMIN),
                "An ADMIN was seeded without configured credentials");
    }

    @Test
    void seedsAdminFromConfiguredCredentials() throws Exception {
        List<User> users = savedUsers("ops@example.com", "a-long-random-password");

        User admin = users.stream().filter(u -> u.getRole() == User.Role.ADMIN)
                .findFirst().orElseThrow();
        assertEquals("ops@example.com", admin.getEmail());
        assertEquals("hashed:a-long-random-password", admin.getPassword());
    }

    @Test
    void neverUsesTheOldHardcodedAdminPassword() throws Exception {
        savedUsers("", "");

        verify(encoder, never()).encode("admin123");
    }

    // With Flyway enabled, V7 already seeds skills/workers/customers but no users.
    // Re-inserting them hit the unique key on skills.name and crashed startup.
    @Test
    void doesNotReseedTablesThatFlywayAlreadyPopulated() throws Exception {
        when(userRepo.count()).thenReturn(0L);
        when(skillRepo.count()).thenReturn(5L);
        when(workerRepo.count()).thenReturn(3L);
        when(customerRepo.count()).thenReturn(2L);
        lenient().when(encoder.encode(any())).thenReturn("hashed");

        new DataInitializer()
                .seedData(userRepo, customerRepo, workerRepo, skillRepo, encoder, "", "")
                .run();

        verify(skillRepo, never()).save(any());
        verify(workerRepo, never()).save(any());
        verify(customerRepo, never()).save(any());
    }

    // The repository is public: a seeded customer with a known password is a
    // login anyone can use on every fresh deployment.
    @Test
    void seedsNoUserWhenNoAdminIsConfigured() throws Exception {
        assertTrue(savedUsers("", "").isEmpty());
    }

    @Test
    void seedsOnlyTheConfiguredAdmin() throws Exception {
        List<User> saved = savedUsers("admin@example.com", "S3cure-Admin!");
        assertEquals(List.of("admin@example.com"), saved.stream().map(User::getEmail).toList());
    }

    @Test
    void neverSeedsTheOldHardcodedCustomerPassword() throws Exception {
        savedUsers("admin@example.com", "S3cure-Admin!");
        verify(encoder, never()).encode("shresth123");
    }

    @Test
    void demoCustomerDoesNotUseARealEmail() throws Exception {
        savedUsers("", "");   // customerRepo.count() is 0, so the demo customer is seeded
        ArgumentCaptor<Customer> c = ArgumentCaptor.forClass(Customer.class);
        verify(customerRepo).save(c.capture());
        assertEquals("demo.customer@example.com", c.getValue().getEmail());
    }
}
