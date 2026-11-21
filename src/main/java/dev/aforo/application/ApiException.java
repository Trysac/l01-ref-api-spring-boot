package dev.aforo.application;

import java.util.List;

/** A failure that maps to one problem of the catalog. */
public class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final ProblemCode problem;
    private final transient List<FieldError> errors;

    /**
     * @param problem the problem code
     * @param detail  human-readable detail (may be null)
     * @param errors  field errors (may be empty)
     */
    public ApiException(ProblemCode problem, String detail, List<FieldError> errors) {
        super(detail == null ? problem.code() : detail);
        this.problem = problem;
        this.errors = List.copyOf(errors);
    }

    /** @param problem the problem code */
    public ApiException(ProblemCode problem) {
        this(problem, null, List.of());
    }

    /** @return the problem code */
    public ProblemCode problem() {
        return problem;
    }

    /** @return the field errors */
    public List<FieldError> errors() {
        return errors;
    }

    /** @return detail given at construction, or null */
    public String detail() {
        String message = getMessage();
        return problem.code().equals(message) ? null : message;
    }

    /**
     * @param problem problem code
     * @return a new exception for that problem
     */
    public static ApiException of(ProblemCode problem) {
        return new ApiException(problem);
    }

    /**
     * A {@code validation-failed} with one field error.
     *
     * @param field field pointer
     * @param en    English message
     * @param es    Spanish message
     * @return the exception
     */
    public static ApiException invalidField(String field, String en, String es) {
        return new ApiException(ProblemCode.VALIDATION_FAILED, en, List.of(new FieldError(field, en, es)));
    }

    /**
     * A {@code malformed-request} naming a query parameter or header.
     *
     * @param parameter parameter name
     * @return the exception
     */
    public static ApiException malformedParameter(String parameter) {
        return new ApiException(ProblemCode.MALFORMED_REQUEST, "Invalid parameter: " + parameter,
                List.of(new FieldError(parameter, "Invalid value", "Valor no válido")));
    }
}
