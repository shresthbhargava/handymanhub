package com.handymanhub.marketplace.dto.response;

import org.springframework.data.domain.Page;

/** The signed-in worker's own customer rating and the reviews behind it, newest first. */
public record WorkerFeedbackDto(RatingSummaryDto rating, Page<ReviewResponseDto> reviews) {
}
