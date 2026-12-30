package com.handymanhub.evidence.dto;

import java.time.LocalDate;
import java.util.List;

/** A finished job the worker can add photos of: no customer, address or notes. */
public record AttachableBookingDto(Long id, String skillName, LocalDate scheduledDate, Trade trade,
                                   List<Task> tasks) {

    public record Trade(Long id, String code, String nameEn, String nameHi) {}

    public record Task(Long id, Long tradeId, String code, String nameEn, String nameHi, int difficulty,
                       boolean safetyCritical) {}
}
