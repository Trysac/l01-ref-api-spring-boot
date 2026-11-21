package dev.aforo.web.api;

import dev.aforo.application.AttendeeCsv;
import dev.aforo.application.BookingService;
import dev.aforo.application.Payload;
import dev.aforo.application.port.SchemaValidator;
import dev.aforo.web.support.ProblemWriter;
import dev.aforo.web.support.RequestContext;
import dev.aforo.web.support.Responses;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Bookings, their transitions and the attendee export. */
@RestController
public class BookingController {

    private static final String ORG = "/api/v1/orgs/{orgId}";

    private final BookingService bookings;
    private final SchemaValidator schemas;
    private final ProblemWriter problems;

    BookingController(BookingService bookings, SchemaValidator schemas, ProblemWriter problems) {
        this.bookings = bookings;
        this.schemas = schemas;
        this.problems = problems;
    }

    @PostMapping(ORG + "/events/{eventId}/bookings")
    ResponseEntity<byte[]> create(HttpServletRequest request, @PathVariable String orgId, @PathVariable String eventId,
                                  @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                  @RequestBody(required = false) byte[] body) {
        BookingService.Outcome outcome = bookings.create(RequestContext.caller(request), orgId, eventId, key,
                Payload.of(body, schemas));
        return switch (outcome) {
            case BookingService.Created created -> ResponseEntity.status(201)
                    .header(HttpHeaders.LOCATION, location(created.booking().orgId(), created.booking().id()))
                    .contentType(MediaType.APPLICATION_JSON).body(created.body());
            case BookingService.Rejected rejected -> {
                byte[] problem;
                try {
                    problem = problems.render(request, rejected.problem(), null, List.of());
                    bookings.recordRejection(rejected, problem, RequestContext.language(request));
                } catch (RuntimeException e) {
                    bookings.release(rejected);
                    throw e;
                }
                yield problem(rejected.problem().status(), problem, RequestContext.language(request), false);
            }
            case BookingService.Replayed replayed -> replayed.status() == 201
                    ? ResponseEntity.status(201).header("Idempotency-Replayed", "true")
                            .header(HttpHeaders.LOCATION, "/api/v1/orgs/" + orgId + "/bookings/" + id(replayed.body()))
                            .contentType(MediaType.APPLICATION_JSON).body(replayed.body())
                    : problem(replayed.status(), replayed.body(),
                            replayed.language() == null ? RequestContext.language(request) : replayed.language(), true);
        };
    }

    @GetMapping(ORG + "/events/{eventId}/bookings")
    ResponseEntity<byte[]> listOfEvent(HttpServletRequest request, @PathVariable String orgId,
                                       @PathVariable String eventId, @RequestParam(required = false) String limit,
                                       @RequestParam(required = false) String cursor,
                                       @RequestParam(required = false) String status) {
        return Responses.ok(bookings.listOfEvent(RequestContext.caller(request), orgId, eventId, limit, cursor, status));
    }

    @GetMapping(ORG + "/events/{eventId}/bookings.csv")
    ResponseEntity<byte[]> csv(HttpServletRequest request, @PathVariable String orgId, @PathVariable String eventId) {
        AttendeeCsv.Document document = bookings.attendees(RequestContext.caller(request), orgId, eventId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "text/csv; charset=utf-8")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + document.filename() + "\"")
                .body(document.content().getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping(ORG + "/bookings/{bookingId}")
    ResponseEntity<byte[]> get(HttpServletRequest request, @PathVariable String orgId, @PathVariable String bookingId) {
        return Responses.ok(bookings.get(RequestContext.caller(request), orgId, bookingId));
    }

    @PostMapping(ORG + "/bookings/{bookingId}/cancel")
    ResponseEntity<byte[]> cancel(HttpServletRequest request, @PathVariable String orgId,
                                  @PathVariable String bookingId) {
        return Responses.ok(bookings.cancel(RequestContext.caller(request), orgId, bookingId));
    }

    @PostMapping(ORG + "/bookings/{bookingId}/check-in")
    ResponseEntity<byte[]> checkIn(HttpServletRequest request, @PathVariable String orgId,
                                   @PathVariable String bookingId) {
        return Responses.ok(bookings.checkIn(RequestContext.caller(request), orgId, bookingId));
    }

    @GetMapping(ORG + "/me/bookings")
    ResponseEntity<byte[]> mine(HttpServletRequest request, @PathVariable String orgId,
                                @RequestParam(required = false) String limit,
                                @RequestParam(required = false) String cursor,
                                @RequestParam(required = false) String status) {
        return Responses.ok(bookings.listMine(RequestContext.caller(request), orgId, limit, cursor, status));
    }

    /** A problem with the language of its body: a replay keeps the recorded one (RN-05, RN-14). */
    private static ResponseEntity<byte[]> problem(int status, byte[] body, String language, boolean replay) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status)
                .header(HttpHeaders.CONTENT_TYPE, ProblemWriter.PROBLEM_JSON)
                .header(HttpHeaders.CONTENT_LANGUAGE, language);
        if (replay) {
            builder.header("Idempotency-Replayed", "true");
        }
        return builder.body(body);
    }

    private static String location(Object orgId, Object bookingId) {
        return "/api/v1/orgs/" + orgId + "/bookings/" + bookingId;
    }

    private static String id(byte[] body) {
        try {
            return dev.aforo.application.Json.MAPPER.readTree(body).path("id").asText();
        } catch (java.io.IOException e) {
            return "";
        }
    }
}
