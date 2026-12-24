package com.handymanhub.identity;

import com.handymanhub.audit.AuditService;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.identity.security.JwtService;
import com.handymanhub.identity.service.PinLoginService;
import com.handymanhub.identity.service.RefreshTokenService;
import com.handymanhub.shared.InvalidCredentialsException;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PinLoginServiceTest {

    // Parallel guessing: this request read the account before another request's
    // fifth failure locked it. The right PIN must still not get in.
    @Test
    void correctPinIsRejectedWhenTheAccountWasLockedMeanwhile() {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        RefreshTokenService refreshTokens = mock(RefreshTokenService.class);
        User worker = User.builder().name("Ravi").role(User.Role.WORKER).build();
        worker.setId(1L);
        worker.setPinHash("hash");
        when(users.findByPhone("9000000000")).thenReturn(Optional.of(worker));
        when(encoder.matches("123456", "hash")).thenReturn(true);
        when(users.resetFailedLoginsUnlessLocked(any(), any())).thenReturn(0);

        PinLoginService service = new PinLoginService(users, encoder, mock(JwtService.class), refreshTokens,
                mock(AuditService.class), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

        assertThrows(InvalidCredentialsException.class, () -> service.login("9000000000", "123456"));
        verifyNoInteractions(refreshTokens);
    }
}
