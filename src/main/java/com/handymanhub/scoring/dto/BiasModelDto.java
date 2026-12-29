package com.handymanhub.scoring.dto;

import com.handymanhub.scoring.BiasModel;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * The current bias model for admins. With no run yet, runId and computedAt are
 * null and version is "none". Leniency and shrunk have 4 decimal places.
 */
public record BiasModelDto(Long runId, String version, Instant computedAt, int itemsUsed, List<Mentor> mentors) {

    public record Mentor(Long mentorProfileId, BigDecimal leniency, int coRatedItems, BigDecimal shrunk) {}

    public static BiasModelDto of(BiasModel model) {
        return new BiasModelDto(model.runId(), model.version(), model.computedAt(), model.itemsUsed(),
                model.mentors().stream()
                        .map(m -> new Mentor(m.mentorProfileId(), m.leniency(), m.coRatedItems(), m.shrunk()))
                        .toList());
    }
}
