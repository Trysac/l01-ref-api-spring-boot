package dev.aforo.web.support;

import dev.aforo.application.ApiException;
import dev.aforo.application.ProblemCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Maps every failure of a controller to a catalog problem. */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private final ProblemWriter problems;

    ApiExceptionHandler(ProblemWriter problems) {
        this.problems = problems;
    }

    /**
     * @param e        failure
     * @param request  request
     * @param response response
     * @throws IOException on write failure
     */
    @ExceptionHandler(ApiException.class)
    public void api(ApiException e, HttpServletRequest request, HttpServletResponse response) throws IOException {
        problems.write(request, response, e.problem(), e.detail(), e.errors());
    }

    /**
     * Routes of the contract that have no handler yet are {@code 404}.
     *
     * @param e        failure
     * @param request  request
     * @param response response
     * @throws IOException on write failure
     */
    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public void notFound(Exception e, HttpServletRequest request, HttpServletResponse response) throws IOException {
        problems.write(request, response, ProblemCode.NOT_FOUND, null, List.of());
    }

    /**
     * @param e        failure
     * @param request  request
     * @param response response
     * @throws IOException on write failure
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public void method(HttpRequestMethodNotSupportedException e, HttpServletRequest request,
                       HttpServletResponse response) throws IOException {
        problems.write(request, response, ProblemCode.METHOD_NOT_ALLOWED, null, List.of());
    }

    /**
     * A query string the container cannot parse is a malformed request.
     *
     * @param e        failure
     * @param request  request
     * @param response response
     * @throws IOException on write failure
     */
    @ExceptionHandler(InvalidParameterException.class)
    public void badQuery(InvalidParameterException e, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problems.write(request, response, ProblemCode.MALFORMED_REQUEST, null, List.of());
    }

    /**
     * Lock wait time-outs under extreme contention: the client may retry.
     *
     * @param e        failure
     * @param request  request
     * @param response response
     * @throws IOException on write failure
     */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public void lock(PessimisticLockingFailureException e, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        LOG.warn("lock failure on {}: {}", request.getRequestURI(), e.getMessage());
        response.setHeader("Retry-After", "1");
        problems.write(request, response, ProblemCode.INTERNAL_ERROR, "Concurrent update, retry", List.of());
    }

    /**
     * @param e        failure
     * @param request  request
     * @param response response
     * @throws IOException on write failure
     */
    @ExceptionHandler(Exception.class)
    public void unexpected(Exception e, HttpServletRequest request, HttpServletResponse response) throws IOException {
        LOG.error("unexpected failure on {} {}", request.getMethod(), request.getRequestURI(), e);
        problems.write(request, response, ProblemCode.INTERNAL_ERROR, null, List.of());
    }
}
