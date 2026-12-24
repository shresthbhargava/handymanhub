package com.handymanhub.identity;

/** What other modules may know about a mentor's profile. */
public record MentorRef(Long mentorProfileId, Long userId, Long tradeId) {}
