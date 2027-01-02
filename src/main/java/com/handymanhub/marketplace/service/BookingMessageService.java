package com.handymanhub.marketplace.service;

import com.handymanhub.identity.ProfileDirectory;
import com.handymanhub.identity.User;
import com.handymanhub.identity.WorkerRef;
import com.handymanhub.marketplace.dto.response.BookingMessageResponseDto;
import com.handymanhub.marketplace.model.Booking;
import com.handymanhub.marketplace.model.Booking.Status;
import com.handymanhub.marketplace.model.BookingMessage;
import com.handymanhub.marketplace.model.BookingMessage.Side;
import com.handymanhub.marketplace.repository.BookingMessageRepository;
import com.handymanhub.marketplace.repository.BookingRepository;
import com.handymanhub.shared.ConflictException;
import com.handymanhub.shared.ResourceNotFoundException;
import com.handymanhub.shared.TooManyRequestsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static com.handymanhub.marketplace.service.Ownership.isAdmin;
import static com.handymanhub.marketplace.service.Ownership.owns;

/**
 * Notes on a booking between its customer and its worker, the only way the two
 * talk (no phone numbers). Only those two read or write them: an admin is
 * refused like anyone else. Open while the booking is PENDING, CONFIRMED or
 * IN_PROGRESS; read-only once it is COMPLETED or CANCELLED.
 *
 * <p>The body is never logged, nor put in an exception message.
 */
@Service
public class BookingMessageService {

    private static final Logger log = LoggerFactory.getLogger(BookingMessageService.class);

    public static final int MAX_LENGTH = 500;
    // A short thread: the latest ones, which is all the screen shows.
    private static final int SHOWN = 100;
    private static final Set<Status> OPEN = Set.of(Status.PENDING, Status.CONFIRMED, Status.IN_PROGRESS);

    private final BookingRepository bookings;
    private final BookingMessageRepository messages;
    private final ProfileDirectory profiles;
    private final Clock clock;
    private final int maxPerWindow;
    private final Duration window;

    // In memory, per user: one instance, as RateLimitFilter. Each holds the times of recent posts.
    private final Map<Long, Deque<Instant>> recentPosts = new ConcurrentHashMap<>();

    public BookingMessageService(BookingRepository bookings, BookingMessageRepository messages,
                                 ProfileDirectory profiles, Clock clock,
                                 @Value("${app.booking-messages.max-per-window:20}") int maxPerWindow,
                                 @Value("${app.booking-messages.window-minutes:10}") int windowMinutes) {
        this.bookings = bookings;
        this.messages = messages;
        this.profiles = profiles;
        this.clock = clock;
        this.maxPerWindow = maxPerWindow;
        this.window = Duration.ofMinutes(windowMinutes);
    }

    @Transactional(readOnly = true)
    public List<BookingMessageResponseDto> list(Long bookingId, User actor) {
        Booking booking = bookings.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
        sideOf(booking, actor);
        List<BookingMessage> latest = new ArrayList<>(messages.findLatest(bookingId, PageRequest.of(0, SHOWN)));
        // The newest at the bottom.
        Collections.reverse(latest);
        return latest.stream().map(message -> toDto(message, actor)).toList();
    }

    @Transactional
    public BookingMessageResponseDto post(Long bookingId, String body, User actor) {
        String text = body == null ? "" : body.strip();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Message is empty");
        }
        if (text.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Message is longer than " + MAX_LENGTH + " characters");
        }
        // Whose it is first, without the lock: a stranger never holds up the booking.
        Booking unlocked = bookings.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
        Side side = sideOf(unlocked, actor);
        // Locked like a status change, so that a message can't land after the booking closed.
        Booking booking = bookings.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
        if (!OPEN.contains(booking.getStatus())) {
            throw new ConflictException("This booking is " + booking.getStatus() + ": its messages are read-only");
        }
        allowPost(actor.getId());

        BookingMessage saved = messages.save(new BookingMessage(bookingId, actor.getId(), side, text,
                clock.instant().truncatedTo(ChronoUnit.MICROS)));
        // That a message was posted, and by which side: never what it says.
        log.info("Booking message posted id={} bookingId={} side={}", saved.getId(), bookingId, side);
        return toDto(saved, actor);
    }

    /** The side the actor is on, or a 403: only the booking's customer and its worker take part. */
    private Side sideOf(Booking booking, User actor) {
        if (actor == null || isAdmin(actor)) {
            throw new AccessDeniedException("Only the booking's customer and worker read its messages");
        }
        if (owns(actor, booking.getCustomer())) {
            return Side.CUSTOMER;
        }
        Long listing = profiles.workerByUserId(actor.getId()).map(WorkerRef::workerListingId).orElse(null);
        if (listing != null && booking.getWorker() != null && Objects.equals(listing, booking.getWorker().getId())) {
            return Side.WORKER;
        }
        throw new AccessDeniedException("Not your booking");
    }

    private void allowPost(Long userId) {
        Instant now = clock.instant();
        Instant oldest = now.minus(window);
        long[] retryAfter = {0};
        recentPosts.compute(userId, (id, posts) -> {
            Deque<Instant> kept = posts == null ? new ArrayDeque<>() : posts;
            while (!kept.isEmpty() && !kept.peekFirst().isAfter(oldest)) {
                kept.pollFirst();
            }
            if (kept.size() >= maxPerWindow) {
                retryAfter[0] = Math.max(1, Duration.between(now, kept.peekFirst().plus(window)).toSeconds());
            } else {
                kept.addLast(now);
            }
            return kept;
        });
        if (retryAfter[0] > 0) {
            log.warn("Booking message rate limit reached userId={}", userId);
            throw new TooManyRequestsException("Too many messages. Try again in " + retryAfter[0] + " seconds.",
                    retryAfter[0]);
        }
    }

    private static BookingMessageResponseDto toDto(BookingMessage message, User actor) {
        return new BookingMessageResponseDto(message.getId(), message.getSenderSide(),
                Objects.equals(message.getSenderUserId(), actor.getId()), message.getBody(), message.getCreatedAt());
    }
}
