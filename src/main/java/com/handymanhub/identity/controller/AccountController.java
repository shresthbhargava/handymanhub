package com.handymanhub.identity.controller;

import com.handymanhub.identity.User;
import com.handymanhub.identity.dto.request.AccountNameRequestDto;
import com.handymanhub.identity.dto.request.PasswordChangeRequestDto;
import com.handymanhub.identity.dto.response.AccountDto;
import com.handymanhub.identity.service.AccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

// Customers only (SecurityConfig).
@Tag(name = "Account", description = "A customer's own name and password")
@RestController
@RequestMapping("/api/v1/me/account")
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @Operation(summary = "The signed-in customer's name and email")
    @GetMapping
    public AccountDto get(@AuthenticationPrincipal User actor) {
        return accounts.get(actor);
    }

    @Operation(summary = "Change the name", description = "2 to 100 characters once trimmed; otherwise a 400.")
    @PutMapping("/name")
    public AccountDto rename(@Valid @RequestBody AccountNameRequestDto body, @AuthenticationPrincipal User actor) {
        return accounts.rename(actor, body.name());
    }

    @Operation(summary = "Change the password",
            description = """
            Needs the current password (a 400 if wrong) and a new one of 8 to 72 characters (a 400
            otherwise). Every other session ends: all refresh tokens but the one sent are revoked.
            At most 5 tries in 15 minutes per user (then a 429).
            """)
    @PostMapping("/password")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody PasswordChangeRequestDto body,
                                               @AuthenticationPrincipal User actor) {
        accounts.changePassword(actor, body.currentPassword(), body.newPassword(), body.refreshToken());
        return ResponseEntity.noContent().build();
    }
}
