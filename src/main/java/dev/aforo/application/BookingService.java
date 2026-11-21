package dev.aforo.application;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.Cursors.Page;
import dev.aforo.application.Cursors.PageRequest;
import dev.aforo.application.model.BookingEntity;
import dev.aforo.application.model.EventEntity;
import dev.aforo.application.model.UserEntity;
import dev.aforo.application.port.BookingRepository;
import dev.aforo.application.port.BusinessClock;
import dev.aforo.application.port.EventRepository;
import dev.aforo.application.port.IdempotencyStore;
import dev.aforo.application.port.UserRepository;
import dev.aforo.application.view.Views;
import dev.aforo.application.view.Views.Counters;
import dev.aforo.domain.BookingStatus;
import dev.aforo.domain.EventRules;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Bookings: create (RN-01..RN-05), read, list, cancel (RN-06, RN-07) and check-in (RN-08).
 * Every decision runs under the event row lock ({@code SELECT ... FOR UPDATE}, ADR-0001), which
 * serializes all bookings of one event and makes RN-02 and RN-04 hold under any concurrency.
 */
@Service
public class BookingService {

    /** How long idempotency records are kept (RN-05). */
    public static final Duration IDEMPOTENCY_TTL = Duration.ofHours(24);

    private static final List<BookingStatus> ACTIVE =
            List.of(BookingStatus.CONFIRMED, BookingStatus.WAITLISTED, BookingStatus.CHECKED_IN);
    private static final Duration CHECK_IN_OPENS = Duration.ofMinutes(30);

    private final BookingRepository bookings;
    private final UserRepository users;
    private final EventRepository events;
    private final BookingQueries queries;
    private final EventCounters counters;
    private final TenantAccess access;
    private final Cursors cursors;
    private final AuditLog audit;
    private final WebhookEvents webhooks;
    private final Promotions promotions;
    private final IdempotencyStore idempotency;
    private final BusinessClock clock;
    private final TransactionTemplate tx;

    BookingService(BookingRepository bookings, UserRepository users, EventRepository events, BookingQueries queries, EventCounters counters,
                   TenantAccess access, Cursors cursors, AuditLog audit, WebhookEvents webhooks, Promotions promotions,
                   IdempotencyStore idempotency, BusinessClock clock, PlatformTransactionManager transactions) {
        this.bookings = bookings;
        this.users = users;
        this.events = events;
        this.queries = queries;
        this.counters = counters;
        this.access = access;
        this.cursors = cursors;
        this.audit = audit;
        this.webhooks = webhooks;
        this.promotions = promotions;
        this.idempotency = idempotency;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
    }

    /** Outcome of {@link #create}. */
    public sealed interface Outcome {
    }

    /**
     * A new booking; its 201 body is already recorded under the key.
     *
     * @param booking the booking
     * @param body    the recorded response body
     */
    public record Created(Views.Booking booking, byte[] body) implements Outcome {
    }

    /**
     * A business rule rejected the request (409); the caller renders the problem and records it
     * with {@link #recordRejection}.
     *
     * @param problem the rule
     * @param userId  key owner
     * @param key     Idempotency-Key
     */
    public record Rejected(ProblemCode problem, UUID userId, UUID key) implements Outcome {
    }

    /**
     * A replay of a recorded outcome.
     *
     * @param status recorded status
     * @param body   recorded body
     */
    public record Replayed(int status, byte[] body, String language) implements Outcome {
    }

    /**
     * {@code POST .../bookings}: 404 (member, visibility), 400 (key, then JSON), 422 (schema,
     * then idempotency mismatch), then under the lock 409 RN-01, RN-02, RN-03.
     *
     * @param caller  caller
     * @param orgId   raw organization id
     * @param eventId raw event id
     * @param keyRaw  raw Idempotency-Key
     * @param body    request body
     * @return the outcome
     */
    public Outcome create(Caller caller, String orgId, String eventId, String keyRaw, Payload body) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        UUID visibleId = access.visibleEvent(tenant, eventId).getId();
        UUID key = Wire.parseUuid(keyRaw).orElseThrow(() -> ApiException.of(ProblemCode.IDEMPOTENCY_KEY_REQUIRED));
        JsonNode json = body.read("BookingCreate");
        int seats = json.get("seats").asInt();
        String hash = Wire.sha256Hex(Json.canonical(json));
        Instant now = clock.now();
        IdempotencyStore.Claim claim = idempotency.claim(caller.userId(), key, hash, now, now.plus(IDEMPOTENCY_TTL));
        switch (claim) {
            case IdempotencyStore.Recorded recorded -> {
                if (!recorded.sameBody()) {
                    throw ApiException.of(ProblemCode.IDEMPOTENCY_MISMATCH);
                }
                return new Replayed(recorded.status(), recorded.body(), recorded.language());
            }
            case IdempotencyStore.InProgress progress -> throw ApiException.of(progress.sameBody()
                    ? ProblemCode.IDEMPOTENCY_IN_PROGRESS : ProblemCode.IDEMPOTENCY_MISMATCH);
            case IdempotencyStore.Claimed claimed -> {
                // proceed below
            }
        }
        try {
            return tx.execute(status -> decide(caller, tenant, visibleId, key, seats));
        } catch (RuntimeException e) {
            idempotency.release(caller.userId(), key);
            throw e;
        }
    }

    /**
     * Records the rendered 409 of a {@link Rejected} outcome so a replay returns it (RN-05).
     *
     * @param rejected the outcome
     * @param body     the problem body
     * @param language its {@code Content-Language}, returned again by a replay (RN-14)
     */
    public void recordRejection(Rejected rejected, byte[] body, String language) {
        idempotency.complete(rejected.userId(), rejected.key(), rejected.problem().status(), body, language);
    }

    /**
     * Frees the key of a {@link Rejected} outcome whose recording failed, so the client can retry.
     *
     * @param rejected the outcome
     */
    public void release(Rejected rejected) {
        idempotency.release(rejected.userId(), rejected.key());
    }

    private Outcome decide(Caller caller, TenantAccess.Tenant tenant, UUID eventId, UUID key, int seats) {
        EventEntity event = events.lockByIdAndOrgId(eventId, tenant.orgId()).orElseThrow(TenantAccess::notFound);
        Instant now = clock.now();
        if (!EventRules.isBookable(event.wireStatus(now), event.getStart(), now)) {
            return new Rejected(ProblemCode.EVENT_NOT_BOOKABLE, caller.userId(), key);
        }
        if (bookings.existsByEventIdAndUserIdAndStatusIn(event.getId(), caller.userId(), ACTIVE)) {
            return new Rejected(ProblemCode.BOOKING_EXISTS, caller.userId(), key);
        }
        Counters taken = counters.of(event.getId());
        BookingStatus status;
        if (taken.seatsTaken() + seats <= event.getCapacity()) {
            status = BookingStatus.CONFIRMED;
        } else if (taken.waitlistTaken() + seats
                <= EventRules.waitlistCapacity(event.getCapacity(), event.isWaitlistEnabled())) {
            status = BookingStatus.WAITLISTED;
        } else {
            return new Rejected(ProblemCode.EVENT_FULL, caller.userId(), key);
        }
        BookingEntity booking = bookings.save(new BookingEntity(UUID.randomUUID(), tenant.orgId(), event.getId(),
                caller.userId(), seats, status, now));
        bookings.flush();
        Views.Booking view = queries.view(booking);
        audit.record(tenant.orgId(), caller.userId(), "booking.create", "booking", booking.getId(), null, view,
                caller.traceId());
        webhooks.booking(status == BookingStatus.CONFIRMED ? "booking.confirmed" : "booking.waitlisted", view);
        byte[] body = Json.bytes(view);
        idempotency.complete(caller.userId(), key, 201, body, null);
        return new Created(view, body);
    }

    /**
     * The booking's user, staff or owner; anyone else gets 404.
     *
     * @param caller    caller
     * @param orgId     raw organization id
     * @param bookingId raw booking id
     * @return the booking
     */
    @Transactional(readOnly = true)
    public Views.Booking get(Caller caller, String orgId, String bookingId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        UUID id = visibleBooking(tenant, bookingId)[0];
        return queries.view(bookings.findById(id).orElseThrow(TenantAccess::notFound));
    }

    /**
     * Staff or owner: bookings of an event by creation.
     *
     * @param caller  caller
     * @param orgId   raw organization id
     * @param eventId raw event id
     * @param limit   raw limit
     * @param cursor  raw cursor
     * @param status  raw status filter
     * @return a page
     */
    @Transactional(readOnly = true)
    public Page<Views.Booking> listOfEvent(Caller caller, String orgId, String eventId, String limit, String cursor,
                                           String status) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        EventEntity event = access.visibleEvent(tenant, eventId);
        tenant.requireStaffOrOwner();
        String scope = "bookings:" + event.getId();
        PageRequest page = cursors.parse(limit, cursor, scope);
        BookingStatus filter = status(status);
        Instant afterAt = page.first() ? null : Instant.ofEpochMilli(Long.parseLong(page.after().get(0)));
        List<BookingEntity> rows = queries.ofEvent(event.getId(), filter, afterAt, page.afterLong(1), page.limit() + 1);
        Page<BookingEntity> slice = cursors.page(rows, page.limit(),
                b -> new Object[] {b.getCreatedAt().toEpochMilli(), b.getSeq()}, scope);
        return new Page<>(queries.views(slice.data()), slice.nextCursor());
    }

    /**
     * The caller's bookings in the organization, newest first.
     *
     * @param caller caller
     * @param orgId  raw organization id
     * @param limit  raw limit
     * @param cursor raw cursor
     * @param status raw status filter
     * @return a page
     */
    @Transactional(readOnly = true)
    public Page<Views.Booking> listMine(Caller caller, String orgId, String limit, String cursor, String status) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        String scope = "my-bookings:" + tenant.orgId() + ":" + caller.userId();
        PageRequest page = cursors.parse(limit, cursor, scope);
        BookingStatus filter = status(status);
        Instant beforeAt = page.first() ? null : Instant.ofEpochMilli(Long.parseLong(page.after().get(0)));
        List<BookingEntity> rows = queries.ofUser(tenant.orgId(), caller.userId(), filter, beforeAt,
                page.first() ? Long.MAX_VALUE : page.afterLong(1), page.limit() + 1);
        Page<BookingEntity> slice = cursors.page(rows, page.limit(),
                b -> new Object[] {b.getCreatedAt().toEpochMilli(), b.getSeq()}, scope);
        return new Page<>(queries.views(slice.data()), slice.nextCursor());
    }

    /**
     * RN-07: a member cancels its own booking before {@code start - cancellationWindowMinutes};
     * staff and owner any booking at any time. Freed seats promote the waitlist (RN-06).
     *
     * @param caller    caller
     * @param orgId     raw organization id
     * @param bookingId raw booking id
     * @return the cancelled booking
     */
    @Transactional
    public Views.Booking cancel(Caller caller, String orgId, String bookingId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        UUID[] ref = visibleBooking(tenant, bookingId);
        EventEntity event = events.lockByIdAndOrgId(ref[1], tenant.orgId()).orElseThrow(TenantAccess::notFound);
        BookingEntity booking = bookings.findById(ref[0]).orElseThrow(TenantAccess::notFound);
        if (booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.CHECKED_IN) {
            throw ApiException.of(ProblemCode.INVALID_TRANSITION);
        }
        Instant now = clock.now();
        if (!tenant.staffOrOwner()
                && !now.isBefore(event.getStart().minus(Duration.ofMinutes(event.getCancellationWindowMinutes())))) {
            throw ApiException.of(ProblemCode.CANCELLATION_WINDOW_CLOSED);
        }
        boolean freedSeats = booking.getStatus() == BookingStatus.CONFIRMED;
        Views.Booking before = queries.view(booking);
        booking.transition(BookingStatus.CANCELLED, now);
        Views.Booking after = Views.Booking.of(booking, null);
        audit.record(tenant.orgId(), caller.userId(), "booking.cancel", "booking", booking.getId(), before, after,
                caller.traceId());
        webhooks.booking("booking.cancelled", after);
        if (freedSeats) {
            promotions.promote(event, caller.traceId());
        }
        return after;
    }

    /**
     * RN-08: staff or owner, confirmed bookings only, between {@code start - 30 min} and {@code end}.
     *
     * @param caller    caller
     * @param orgId     raw organization id
     * @param bookingId raw booking id
     * @return the checked-in booking
     */
    @Transactional
    public Views.Booking checkIn(Caller caller, String orgId, String bookingId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        UUID[] ref = visibleBooking(tenant, bookingId);
        tenant.requireStaffOrOwner();
        EventEntity event = events.lockByIdAndOrgId(ref[1], tenant.orgId()).orElseThrow(TenantAccess::notFound);
        BookingEntity booking = bookings.findById(ref[0]).orElseThrow(TenantAccess::notFound);
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw ApiException.of(ProblemCode.INVALID_TRANSITION);
        }
        Instant now = clock.now();
        if (now.isBefore(event.getStart().minus(CHECK_IN_OPENS)) || now.isAfter(event.getEnd())) {
            throw ApiException.of(ProblemCode.CHECK_IN_WINDOW_CLOSED);
        }
        Views.Booking before = queries.view(booking);
        booking.transition(BookingStatus.CHECKED_IN, now);
        Views.Booking after = Views.Booking.of(booking, null);
        audit.record(tenant.orgId(), caller.userId(), "booking.check_in", "booking", booking.getId(), before, after,
                caller.traceId());
        webhooks.booking("booking.checked_in", after);
        return after;
    }

    /**
     * RN-13 attendee export: confirmed and checked-in bookings by creation (staff or owner).
     *
     * @param caller  caller
     * @param orgId   raw organization id
     * @param eventId raw event id
     * @return the CSV document
     */
    @Transactional(readOnly = true)
    public AttendeeCsv.Document attendees(Caller caller, String orgId, String eventId) {
        TenantAccess.Tenant tenant = access.member(caller, orgId);
        EventEntity event = access.visibleEvent(tenant, eventId);
        tenant.requireStaffOrOwner();
        List<BookingEntity> rows = queries.attendees(event.getId());
        Map<UUID, UserEntity> byId = users.findAllById(rows.stream().map(BookingEntity::getUserId).distinct().toList())
                .stream().collect(Collectors.toMap(UserEntity::getId, Function.identity()));
        return AttendeeCsv.render(event.getId(), rows, byId);
    }

    /**
     * 404 unless the booking exists in the organization and, for a member, is its own.
     *
     * @return {@code [bookingId, eventId]}
     */
    private UUID[] visibleBooking(TenantAccess.Tenant tenant, String bookingId) {
        UUID id = TenantAccess.id(bookingId);
        List<Object[]> rows = bookings.owner(id, tenant.orgId());
        if (rows.isEmpty()) {
            throw TenantAccess.notFound();
        }
        UUID eventId = (UUID) rows.get(0)[0];
        UUID userId = (UUID) rows.get(0)[1];
        if (!tenant.staffOrOwner() && !userId.equals(tenant.userId())) {
            throw TenantAccess.notFound();
        }
        return new UUID[] {id, eventId};
    }

    private static BookingStatus status(String raw) {
        return raw == null ? null
                : BookingStatus.fromWire(raw).orElseThrow(() -> ApiException.malformedParameter("status"));
    }
}
