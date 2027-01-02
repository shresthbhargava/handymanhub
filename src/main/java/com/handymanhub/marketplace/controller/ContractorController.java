package com.handymanhub.marketplace.controller;

import com.handymanhub.marketplace.dto.request.ContractorRequestDto;
import com.handymanhub.marketplace.dto.response.ContractorResponseDto;
import com.handymanhub.marketplace.model.Contractor;
import com.handymanhub.marketplace.service.ContractorService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
@Tag(name = "Contractors", description = "Manage contractors — verified contractors can be booked for team jobs")
@RestController
@RequestMapping("/api/v1/contractors")
public class ContractorController {

    private final ContractorService contractorService;

    public ContractorController(ContractorService contractorService) {
        this.contractorService = contractorService;
    }
    @Operation(summary = "Get all contractors")
    @GetMapping
    public ResponseEntity<List<ContractorResponseDto>> getAll() {
        return ResponseEntity.ok(
                contractorService.getAll().stream()
                        .map(this::toDto)
                        .collect(Collectors.toList())
        );
    }
    @Operation(summary = "Get contractor by ID")
    @GetMapping("/{id}")
    public ResponseEntity<ContractorResponseDto> getById(@PathVariable Long id) {
        return ResponseEntity.ok(toDto(contractorService.getById(id)));
    }
    @Operation(summary = "Get all verified contractors", description = "Only verified contractors appear to customers for booking")
    @GetMapping("/verified")
    public ResponseEntity<List<ContractorResponseDto>> getVerified() {
        return ResponseEntity.ok(
                contractorService.getVerified().stream()
                        .map(this::toDto)
                        .collect(Collectors.toList())
        );
    }
    @Operation(summary = "Get contractors by pincode")
    @GetMapping("/pincode/{pincode}")
    public ResponseEntity<List<ContractorResponseDto>> getByPincode(@PathVariable String pincode) {
        return ResponseEntity.ok(
                contractorService.getByPincode(pincode).stream()
                        .map(this::toDto)
                        .collect(Collectors.toList())
        );
    }
    @Operation(summary = "Register a new contractor")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Contractor registered"),
            @ApiResponse(responseCode = "400", description = "Phone or email already registered")
    })
    @PostMapping
    public ResponseEntity<ContractorResponseDto> create(@Valid @RequestBody ContractorRequestDto dto) {
        Contractor created = contractorService.create(
                dto.getName(), dto.getPhone(), dto.getEmail(),
                dto.getPincode(), dto.getCompanyName()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(created));
    }
    @Operation(summary = "Update contractor details")
    @PutMapping("/{id}")
    public ResponseEntity<ContractorResponseDto> update(@PathVariable Long id,
                                                        @Valid @RequestBody ContractorRequestDto dto) {
        Contractor updated = contractorService.update(
                id, dto.getName(), dto.getPhone(), dto.getEmail(),
                dto.getPincode(), dto.getCompanyName()
        );
        return ResponseEntity.ok(toDto(updated));
    }
    @Operation(
            summary = "Verify a contractor",
            description = "Admin action — marks a contractor as verified. Only verified contractors can be booked by customers."
    )
    @ApiResponse(responseCode = "200", description = "Contractor verified successfully")
    @PatchMapping("/{id}/verify")
    public ResponseEntity<ContractorResponseDto> verify(@PathVariable Long id) {
        return ResponseEntity.ok(toDto(contractorService.verify(id)));
    }
    @Operation(summary = "Delete a contractor")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        contractorService.delete(id);
        return ResponseEntity.noContent().build();
    }

    // /verified is a public read and the rest are open to any logged-in caller:
    // a contractor's phone and email are for admins only. Customers and workers
    // talk through a booking's notes, never by phone.
    private static boolean callerIsAdmin() {
        Authentication caller = SecurityContextHolder.getContext().getAuthentication();
        return caller != null && caller.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN"));
    }

    private ContractorResponseDto toDto(Contractor c) {
        boolean admin = callerIsAdmin();
        return ContractorResponseDto.builder()
                .id(c.getId())
                .name(c.getName())
                .phone(admin ? c.getPhone() : null)
                .email(admin ? c.getEmail() : null)
                .pincode(c.getPincode())
                .companyName(c.getCompanyName())
                .verified(c.getVerified())
                .workerCount(0)
                .createdAt(c.getCreatedAt())
                .build();
    }
}