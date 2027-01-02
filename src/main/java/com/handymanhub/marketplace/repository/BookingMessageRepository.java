package com.handymanhub.marketplace.repository;

import com.handymanhub.marketplace.model.BookingMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface BookingMessageRepository extends JpaRepository<BookingMessage, Long> {

    /** The booking's latest messages, the newest first. */
    @Query("SELECT m FROM BookingMessage m WHERE m.bookingId = :bookingId ORDER BY m.id DESC")
    List<BookingMessage> findLatest(@Param("bookingId") Long bookingId, Pageable pageable);
}
