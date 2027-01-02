package com.handymanhub.marketplace.dto.request;

import jakarta.validation.constraints.*;

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Frontend sends ONLY the booking ID and rating.
// Customer, worker, contractor are all extracted FROM the booking
// by the service — the reviewer doesn't choose them.
//
// This prevents a malicious user from reviewing a worker they
// never booked with. The booking itself determines who gets reviewed.
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

public class ReviewRequestDto {

    @NotNull(message = "Booking ID is required")
    private Long bookingId;

    @NotNull(message = "Rating is required")
    @Min(value = 1, message = "Rating must be at least 1")
    @Max(value = 5, message = "Rating must be at most 5")
    private Integer rating;

    // The detailed rating: each 1-5, each optional.
    @Min(value = 1, message = "punctuality must be at least 1")
    @Max(value = 5, message = "punctuality must be at most 5")
    private Integer punctuality;

    @Min(value = 1, message = "workQuality must be at least 1")
    @Max(value = 5, message = "workQuality must be at most 5")
    private Integer workQuality;

    @Min(value = 1, message = "behaviour must be at least 1")
    @Max(value = 5, message = "behaviour must be at most 5")
    private Integer behaviour;

    @Min(value = 1, message = "cleanliness must be at least 1")
    @Max(value = 5, message = "cleanliness must be at most 5")
    private Integer cleanliness;

    @Size(max = 500, message = "Comment must be at most 500 characters")
    private String comment;

    public Long getBookingId()              { return bookingId; }
    public void setBookingId(Long bookingId) { this.bookingId = bookingId; }

    public Integer getRating()              { return rating; }
    public void setRating(Integer rating)   { this.rating = rating; }

    public Integer getPunctuality()           { return punctuality; }
    public void setPunctuality(Integer v)     { this.punctuality = v; }

    public Integer getWorkQuality()           { return workQuality; }
    public void setWorkQuality(Integer v)     { this.workQuality = v; }

    public Integer getBehaviour()             { return behaviour; }
    public void setBehaviour(Integer v)       { this.behaviour = v; }

    public Integer getCleanliness()           { return cleanliness; }
    public void setCleanliness(Integer v)     { this.cleanliness = v; }

    public String getComment()              { return comment; }
    public void setComment(String comment)  { this.comment = comment; }
}