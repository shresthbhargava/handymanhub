package com.handymanhub.marketplace.controller;

import com.handymanhub.identity.User;
import com.handymanhub.marketplace.dto.request.AddressRequestDto;
import com.handymanhub.marketplace.dto.response.AddressResponseDto;
import com.handymanhub.marketplace.service.CustomerAddressService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

// Customers only (SecurityConfig); whose address it is, in the service.
@Tag(name = "Saved addresses", description = "A customer's own saved addresses, at most five")
@RestController
@RequestMapping("/api/v1/me/addresses")
public class CustomerAddressController {

    private final CustomerAddressService addresses;

    public CustomerAddressController(CustomerAddressService addresses) {
        this.addresses = addresses;
    }

    @Operation(summary = "The customer's saved addresses, the first saved first")
    @GetMapping
    public List<AddressResponseDto> list(@AuthenticationPrincipal User actor) {
        return addresses.list(actor);
    }

    @Operation(summary = "Save an address",
            description = "Label 1–40, address 5–300 characters, a 6-digit PIN code (else a 400). A sixth is a 409.")
    @PostMapping
    public ResponseEntity<AddressResponseDto> create(@Valid @RequestBody AddressRequestDto body,
                                                     @AuthenticationPrincipal User actor) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(addresses.create(actor, body.label(), body.addressText(), body.pincode()));
    }

    @Operation(summary = "Change a saved address",
            description = "Bookings already made keep the address they were made with. Another customer's is a 404.")
    @PutMapping("/{id}")
    public AddressResponseDto update(@PathVariable Long id, @Valid @RequestBody AddressRequestDto body,
                                     @AuthenticationPrincipal User actor) {
        return addresses.update(actor, id, body.label(), body.addressText(), body.pincode());
    }

    @Operation(summary = "Delete a saved address", description = "Another customer's is a 404.")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal User actor) {
        addresses.delete(actor, id);
        return ResponseEntity.noContent().build();
    }
}
