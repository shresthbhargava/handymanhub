package com.handymanhub.config;

import com.handymanhub.identity.User;
import com.handymanhub.identity.config.AdminAccountSeeder;
import com.handymanhub.identity.repository.UserRepository;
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
class AdminAccountSeederTest {

    @Mock UserRepository userRepo;
    @Mock PasswordEncoder encoder;

    private List<User> savedUsers(String adminEmail, String adminPassword) throws Exception {
        when(userRepo.count()).thenReturn(0L);
        lenient().when(encoder.encode(any())).thenAnswer(inv -> "hashed:" + inv.getArgument(0));

        new AdminAccountSeeder().seedAdmin(userRepo, encoder, adminEmail, adminPassword).run();

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepo, atLeast(0)).save(captor.capture());
        return captor.getAllValues();
    }

    // The repository is public: a seeded account with a known password is a
    // login anyone can use on every fresh deployment.
    @Test
    void seedsNoUserWhenNoAdminIsConfigured() throws Exception {
        assertTrue(savedUsers("", "").isEmpty());
    }

    @Test
    void seedsOnlyTheConfiguredAdmin() throws Exception {
        List<User> saved = savedUsers("ops@example.com", "a-long-random-password");

        assertEquals(1, saved.size());
        assertEquals("ops@example.com", saved.get(0).getEmail());
        assertEquals(User.Role.ADMIN, saved.get(0).getRole());
        assertEquals("hashed:a-long-random-password", saved.get(0).getPassword());
    }

    @Test
    void neverUsesTheOldHardcodedPasswords() throws Exception {
        savedUsers("ops@example.com", "a-long-random-password");

        verify(encoder, never()).encode("admin123");
        verify(encoder, never()).encode("shresth123");
    }

    @Test
    void doesNothingWhenUsersAlreadyExist() throws Exception {
        when(userRepo.count()).thenReturn(3L);

        new AdminAccountSeeder().seedAdmin(userRepo, encoder, "ops@example.com", "pw-123456789").run();

        verify(userRepo, never()).save(any());
    }
}
