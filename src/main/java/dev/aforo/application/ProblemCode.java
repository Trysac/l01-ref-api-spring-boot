package dev.aforo.application;

/** Problem codes of {@code contract/problems.yaml}; the code is the last segment of the type URI. */
public enum ProblemCode {
    MALFORMED_REQUEST("malformed-request", 400),
    IDEMPOTENCY_KEY_REQUIRED("idempotency-key-required", 400),
    INVALID_CURSOR("invalid-cursor", 400),
    UNAUTHORIZED("unauthorized", 401),
    INVALID_CREDENTIALS("invalid-credentials", 401),
    REFRESH_REUSED("refresh-reused", 401),
    FORBIDDEN("forbidden", 403),
    NOT_FOUND("not-found", 404),
    METHOD_NOT_ALLOWED("method-not-allowed", 405),
    EMAIL_TAKEN("email-taken", 409),
    SLUG_TAKEN("slug-taken", 409),
    MEMBER_EXISTS("member-exists", 409),
    LAST_OWNER("last-owner", 409),
    BOOKING_EXISTS("booking-exists", 409),
    EVENT_FULL("event-full", 409),
    EVENT_NOT_BOOKABLE("event-not-bookable", 409),
    INVALID_TRANSITION("invalid-transition", 409),
    CAPACITY_BELOW_TAKEN("capacity-below-taken", 409),
    EVENT_NOT_EDITABLE("event-not-editable", 409),
    CANCELLATION_WINDOW_CLOSED("cancellation-window-closed", 409),
    CHECK_IN_WINDOW_CLOSED("check-in-window-closed", 409),
    IDEMPOTENCY_IN_PROGRESS("idempotency-in-progress", 409),
    PRECONDITION_FAILED("precondition-failed", 412),
    PAYLOAD_TOO_LARGE("payload-too-large", 413),
    VALIDATION_FAILED("validation-failed", 422),
    IDEMPOTENCY_MISMATCH("idempotency-mismatch", 422),
    PRECONDITION_REQUIRED("precondition-required", 428),
    RATE_LIMITED("rate-limited", 429),
    INTERNAL_ERROR("internal-error", 500);

    private final String code;
    private final int status;

    ProblemCode(String code, int status) {
        this.code = code;
        this.status = status;
    }

    /** @return the stable short code */
    public String code() {
        return code;
    }

    /** @return the HTTP status */
    public int status() {
        return status;
    }
}
