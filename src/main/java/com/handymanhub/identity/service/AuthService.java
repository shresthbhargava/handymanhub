package com.handymanhub.identity.service;

import com.handymanhub.identity.service.RefreshTokenService;

import com.handymanhub.identity.dto.request.LoginRequestDto;
import com.handymanhub.identity.dto.request.RefreshTokenRequestDto;
import com.handymanhub.identity.dto.request.RegisterRequestDto;
import com.handymanhub.identity.dto.response.AuthResponseDto;
import com.handymanhub.identity.User;
import com.handymanhub.identity.CustomerLinker;
import com.handymanhub.identity.repository.UserRepository;
import com.handymanhub.identity.security.JwtService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final CustomerLinker customerLinker;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtUtil;
    private final AuthenticationManager authenticationManager;
    private final RefreshTokenService refreshTokenService;

    public AuthService(UserRepository userRepository,
                       CustomerLinker customerLinker,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtUtil,
                       AuthenticationManager authenticationManager,
                       RefreshTokenService refreshTokenService) {
        this.userRepository = userRepository;
        this.customerLinker = customerLinker;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.authenticationManager = authenticationManager;
        this.refreshTokenService = refreshTokenService;
    }

    // Only customers have a customer record. Workers, mentors, assessors and
    // admins log in too, but creating a customer row for them would let them
    // book and review as customers.
    private Long getOrCreateCustomer(User user) {
        if (user.getRole() == User.Role.CUSTOMER) {
            return customerLinker.linkCustomer(user);
        }
        return null;
    }

    @Transactional
    public AuthResponseDto register(RegisterRequestDto dto) {
        log.info("Registering new user email={}", dto.getEmail());

        if (userRepository.existsByEmail(dto.getEmail())) {
            throw new IllegalArgumentException("Email already registered: " + dto.getEmail());
        }

        User user = User.builder()
                .name(dto.getName())
                .email(dto.getEmail())
                .password(passwordEncoder.encode(dto.getPassword()))
                .role(User.Role.CUSTOMER)
                .build();

        User saved = userRepository.save(user);
        Long customerId = getOrCreateCustomer(saved);
        String accessToken = jwtUtil.generateToken(saved);
        String refreshToken = refreshTokenService.createToken(saved);

        log.info("User registered id={} email={} customerId={}", saved.getId(), saved.getEmail(), customerId);

        return AuthResponseDto.builder()
                .token(accessToken)
                .refreshToken(refreshToken)
                .userId(saved.getId())
                .customerId(customerId)
                .name(saved.getName())
                .email(saved.getEmail())
                .role(saved.getRole().name())
                .build();
    }

    public AuthResponseDto login(LoginRequestDto dto) {
        log.info("Login attempt email={}", dto.getEmail());

        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(dto.getEmail(), dto.getPassword())
        );

        User user = userRepository.findByEmail(dto.getEmail())
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        Long customerId = getOrCreateCustomer(user);
        String accessToken = jwtUtil.generateToken(user);
        String refreshToken = refreshTokenService.createToken(user);

        log.info("User logged in email={} customerId={}", dto.getEmail(), customerId);

        return AuthResponseDto.builder()
                .token(accessToken)
                .refreshToken(refreshToken)
                .userId(user.getId())
                .customerId(customerId)
                .name(user.getName())
                .email(user.getEmail())
                .role(user.getRole().name())
                .build();
    }

    // READ_COMMITTED, and nothing read before the rotation: what it reads after
    // locking the user must include what the previous holder committed.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AuthResponseDto refreshToken(RefreshTokenRequestDto dto) {
        String oldRawToken = dto.getRefreshToken();
        log.info("Token refresh request received");

        RefreshTokenService.Rotation rotation = refreshTokenService.rotateToken(oldRawToken);
        User user = rotation.user();
        Long customerId = getOrCreateCustomer(user);
        String newAccessToken = jwtUtil.generateToken(user);
        String newRefreshToken = rotation.refreshToken();

        log.info("Tokens refreshed for user id={}", user.getId());

        return AuthResponseDto.builder()
                .token(newAccessToken)
                .refreshToken(newRefreshToken)
                .userId(user.getId())
                .customerId(customerId)
                .name(user.getName())
                .email(user.getEmail())
                .role(user.getRole().name())
                .build();
    }

    @Transactional
    public void logout(RefreshTokenRequestDto dto) {
        log.info("Logout request received");
        refreshTokenService.revokeToken(dto.getRefreshToken());
        log.info("User logged out successfully");
    }
}
