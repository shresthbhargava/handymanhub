package com.handymanhub.pilot.dto;

import java.time.Instant;
import java.util.List;

/**
 * The pilot coordinator's weekly operations report. The window is [from, to),
 * with to the time the report was made. Counts named for the window cover it;
 * the others (open and overdue assignments, single-rater items, stale drafts)
 * are the state at {@code to}. biasModel names the current mentor bias model,
 * as in "dev-shrink-1 run 12", or is "none" before the first run;
 * biasModelComputedAt is when that model was computed (null before the first
 * run), so a missed nightly run shows in the report.
 */
public record OpsReportDto(
        int days,
        Instant from,
        Instant to,
        long evidenceSubmitted,
        long assessmentsRecorded,
        long openAssignments,
        long overdueAssignments,
        long needsSecondRater,
        long staleDrafts,
        long practicalTestsRecorded,
        long consentWithdrawals,
        String biasModel,
        Instant biasModelComputedAt,
        Turnaround turnaround) {

    /**
     * Hours from an assignment's assigned_at to the mentor's first assessment
     * of the item, for first assessments written in the window; revisions are
     * left out. medianHours is null when there are none.
     */
    public record Turnaround(Double medianHours, int assessments, List<MentorTurnaround> perMentor) {}

    /** One mentor with any assessment in the window, revisions included; lowest profile id first. */
    public record MentorTurnaround(Long mentorProfileId, String mentorName, int assessments, Double medianHours) {}
}
