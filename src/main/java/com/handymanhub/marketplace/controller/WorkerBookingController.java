package com.handymanhub.marketplace.controller;

import com.handymanhub.marketplace.dto.response.BookingResponseDto;
import com.handymanhub.marketplace.service.AdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Worker Bookings", description = "A worker's booking history, for admins")
@RestController
@RequestMapping("/api/v1")
public class WorkerBookingController {

    private final AdminService adminService;

    public WorkerBookingController(AdminService adminService) {
        this.adminService = adminService;
    }

    @Operation(
            summary = "Get bookings for a specific worker",
            description = "Returns paginated list of bookings assigned to this worker. Useful for worker dashboard."
    )
    @GetMapping("/bookings/worker/{workerId}")
    public ResponseEntity<Page<BookingResponseDto>> getWorkerBookings(
            @PathVariable Long workerId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(
                adminService.getWorkerBookings(workerId, PageRequest.of(page, size)));
    }
}
