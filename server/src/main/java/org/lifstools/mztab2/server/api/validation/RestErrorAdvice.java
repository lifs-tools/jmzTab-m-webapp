/*
 * Copyright 2026 LIFS Tools Consortium.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.lifstools.mztab2.server.api.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import org.lifstools.mztab.validator.webapp.engine.EngineBusyException;
import org.lifstools.mztab.validator.webapp.engine.EngineMessages;
import org.lifstools.mztab.validator.webapp.engine.EngineRejection;
import org.lifstools.mztab.validator.webapp.engine.EngineRequestException;
import org.lifstools.mztab.validator.webapp.engine.EngineUnavailableException;
import org.lifstools.mztab.validator.webapp.engine.ReportTimeoutException;
import org.lifstools.mztab.validator.webapp.service.validation.SynchronousLimiter;
import org.lifstools.mztab2.server.api.ConvertApiController;
import org.lifstools.mztab2.server.api.ValidateApiController;
import org.lifstools.mztab2.server.api.ValidatePlainApiController;
import org.lifstools.mztab.validator.webapp.domain.ErrorResponse;
import org.lifstools.mztab.validator.webapp.session.StorageFullException;
import org.lifstools.mztab.validator.webapp.session.UploadMissingException;
import org.lifstools.mztab.validator.engine.api.EngineErrorCode;
import org.lifstools.mztab.validator.engine.api.ValidationMessage;
import org.lifstools.mztab.validator.webapp.workingcopy.NewFileRefusedException;
import org.lifstools.mztab.validator.webapp.workingcopy.NoSuchWorkingCopyException;
import org.lifstools.mztab.validator.webapp.workingcopy.CopyReplacedException;
import org.lifstools.mztab.validator.webapp.workingcopy.NothingToUndoException;
import org.lifstools.mztab.validator.webapp.workingcopy.NotUtf8Exception;
import org.lifstools.mztab.validator.webapp.workingcopy.StaleRevisionException;
import org.lifstools.mztab.validator.webapp.workingcopy.TooLargeException;
import org.lifstools.mztab.validator.webapp.workingcopy.WorkingCopyBusyException;
import org.lifstools.mztab.validator.webapp.workingcopy.WorkingCopyConflictException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Answers errors of the REST endpoints as JSON {@link ErrorResponse} bodies. Standard Spring MVC exceptions keep
 * their status codes.
 */
@RestControllerAdvice(assignableTypes = {ValidationsApiController.class, ExamplesApiController.class,
    AppInfoApiController.class, ValidationProfilesApiController.class, ConvertApiController.class, ValidateApiController.class,
    ValidatePlainApiController.class, GuidanceApiController.class, WorkingCopiesApiController.class})
public class RestErrorAdvice extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(RestErrorAdvice.class);

    static final String TOO_LARGE = "The uploaded file is too large.";

    /** The {@code error} of a 422 for a file that is not UTF-8. */
    public static final String NOT_UTF8 = "not_utf8";

    /** The {@code error} of the 409 for a generation that is not the copy's: the copy was created again. */
    public static final String COPY_REPLACED = "copy_replaced";

    /** The {@code error} of the 409 for an undo or redo with nothing to undo or redo. */
    public static final String NOTHING_TO_UNDO = "nothing_to_undo";

    /** The {@code error} of a 422 for a file over a cap of the editor (lines, or cells in a line). */
    public static final String TOO_LARGE_FOR_EDITOR = "too_large";

    /** The message of a 503 for a run that found the background queue full. */
    static final String QUEUE_FULL = "Too many files are being checked. Please try again in a moment.";
    static final String REPORT_TIMEOUT = "The report took too long to build.";
    static final String UPLOAD_GONE = "The uploaded file is no longer available. Please upload it again.";
    static final String ENGINE_REJECTED = "The engine rejected the file: ";
    static final String IO_FAILED = "The server could not read or write a file for this request.";

    /** When a client may retry a request that found no free slot. */
    static final String RETRY_AFTER_SECONDS = "5";

    @ExceptionHandler(UnknownValidationException.class)
    public ResponseEntity<ErrorResponse> notFound(UnknownValidationException e, HttpServletRequest request) {
        return respond(HttpStatus.NOT_FOUND, e.getMessage(), request);
    }

    @ExceptionHandler(NoSuchWorkingCopyException.class)
    public ResponseEntity<ErrorResponse> noSuchCopy(NoSuchWorkingCopyException e, HttpServletRequest request) {
        return respond(HttpStatus.NOT_FOUND, e.getMessage(), request);
    }

    /** An edit, undo or redo of an out-of-date revision: the client reloads the copy. */
    @ExceptionHandler(StaleRevisionException.class)
    public ResponseEntity<ErrorResponse> staleRevision(StaleRevisionException e, HttpServletRequest request) {
        return respond(HttpStatus.CONFLICT, e.getMessage(), request);
    }

    /** Nothing to undo or redo, or no valid current state for a JSON download; only the working copies throw it. */
    @ExceptionHandler(WorkingCopyConflictException.class)
    public ResponseEntity<ErrorResponse> copyConflict(WorkingCopyConflictException e, HttpServletRequest request) {
        return respond(HttpStatus.CONFLICT, e.getMessage(), request);
    }

    /** An undo or redo with nothing to do: the client re-reads the copy, whose buttons then show it. */
    @ExceptionHandler(NothingToUndoException.class)
    public ResponseEntity<ErrorResponse> nothingToUndo(NothingToUndoException e, HttpServletRequest request) {
        HttpStatus status = HttpStatus.CONFLICT;
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
            .body(new ErrorResponse(status, NOTHING_TO_UNDO, e.getMessage(), request.getRequestURI()));
    }

    /** An edit, undo or redo that names the generation of a copy that was deleted and created again. */
    @ExceptionHandler(CopyReplacedException.class)
    public ResponseEntity<ErrorResponse> copyReplaced(CopyReplacedException e, HttpServletRequest request) {
        HttpStatus status = HttpStatus.CONFLICT;
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
            .body(new ErrorResponse(status, COPY_REPLACED, e.getMessage(), request.getRequestURI()));
    }

    /** A copy of a file that is not UTF-8; {@code error} is {@value #NOT_UTF8}, the message names the line. */
    @ExceptionHandler(NotUtf8Exception.class)
    public ResponseEntity<ErrorResponse> notUtf8(NotUtf8Exception e, HttpServletRequest request) {
        HttpStatus status = HttpStatus.UNPROCESSABLE_ENTITY;
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
            .body(new ErrorResponse(status, NOT_UTF8, e.getMessage(), request.getRequestURI()));
    }

    /** A copy of a file over a cap of the editor; {@code error} is {@value #TOO_LARGE_FOR_EDITOR}, the message names the cap. */
    @ExceptionHandler(TooLargeException.class)
    public ResponseEntity<ErrorResponse> tooLarge(TooLargeException e, HttpServletRequest request) {
        HttpStatus status = HttpStatus.UNPROCESSABLE_ENTITY;
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
            .body(new ErrorResponse(status, TOO_LARGE_FOR_EDITOR, e.getMessage(), request.getRequestURI()));
    }

    /** A new file whose choices do not fit together (version, repository rules, content profile, mzTab-ID). */
    @ExceptionHandler(NewFileRefusedException.class)
    public ResponseEntity<ErrorResponse> newFileRefused(NewFileRefusedException e, HttpServletRequest request) {
        return respond(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage(), request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> badRequest(Exception e, HttpServletRequest request) {
        return respond(HttpStatus.BAD_REQUEST, e.getMessage(), request);
    }

    @ExceptionHandler(SynchronousLimiter.BusyException.class)
    public ResponseEntity<ErrorResponse> busy(SynchronousLimiter.BusyException e, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
            .contentType(MediaType.APPLICATION_JSON).body(new ErrorResponse(HttpStatus.SERVICE_UNAVAILABLE,
                HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(), e.getMessage(), request.getRequestURI()));
    }

    /** The engine of the file's line is busy: the same answer as no free slot here, with the engine's delay. */
    @ExceptionHandler(EngineBusyException.class)
    public ResponseEntity<ErrorResponse> engineBusy(EngineBusyException e, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .header(HttpHeaders.RETRY_AFTER, Long.toString(e.retryAfter().toSeconds()))
            .contentType(MediaType.APPLICATION_JSON).body(new ErrorResponse(HttpStatus.SERVICE_UNAVAILABLE,
                HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(), SynchronousLimiter.BUSY, request.getRequestURI()));
    }

    @ExceptionHandler(EngineUnavailableException.class)
    public ResponseEntity<ErrorResponse> engineUnavailable(EngineUnavailableException e, HttpServletRequest request) {
        log.warn("{} {}: the engine for mzTab-M {} is unavailable: {}", request.getMethod(), request.getRequestURI(),
            e.line(), e.getCause() == null ? e.getMessage() : e.getCause().toString());
        return respond(HttpStatus.SERVICE_UNAVAILABLE, EngineMessages.unavailable(e.line()), request);
    }

    /** The engine is up but did not write the report within the job timeout. */
    @ExceptionHandler(ReportTimeoutException.class)
    public ResponseEntity<ErrorResponse> reportTimeout(ReportTimeoutException e, HttpServletRequest request) {
        log.warn("{} {}: the engine for mzTab-M {} timed out writing the report: {}", request.getMethod(),
            request.getRequestURI(), e.line(), e.getCause() == null ? e.getMessage() : e.getCause().toString());
        return respond(HttpStatus.GATEWAY_TIMEOUT, REPORT_TIMEOUT, request);
    }

    /** A working copy locked by another change past the busy timeout: retry, as for a busy engine. */
    @ExceptionHandler(WorkingCopyBusyException.class)
    public ResponseEntity<ErrorResponse> copyBusy(WorkingCopyBusyException e, HttpServletRequest request) {
        if (e.getCause() instanceof RejectedExecutionException) {
            log.warn("{} {}: the run queue is full: {}", request.getMethod(), request.getRequestURI(),
                e.getCause().toString());
        } else {
            log.warn("{} {}: the working copy stayed locked: {}", request.getMethod(), request.getRequestURI(),
                e.getCause() == null ? e.getMessage() : e.getCause().toString());
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
            .contentType(MediaType.APPLICATION_JSON).body(new ErrorResponse(HttpStatus.SERVICE_UNAVAILABLE,
                HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(), e.getMessage(), request.getRequestURI()));
    }

    /** The background executor has no room for another run (e.g. a working copy's check): retry shortly. */
    @ExceptionHandler(RejectedExecutionException.class)
    public ResponseEntity<ErrorResponse> queueFull(RejectedExecutionException e, HttpServletRequest request) {
        log.warn("{} {}: the background queue is full: {}", request.getMethod(), request.getRequestURI(),
            e.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
            .contentType(MediaType.APPLICATION_JSON).body(new ErrorResponse(HttpStatus.SERVICE_UNAVAILABLE,
                HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(), QUEUE_FULL, request.getRequestURI()));
    }

    /** The stored upload of a validation is gone while its record stayed, e.g. after a storage cleanup. */
    @ExceptionHandler(UploadMissingException.class)
    public ResponseEntity<ErrorResponse> uploadGone(UploadMissingException e, HttpServletRequest request) {
        log.warn("{} {}: {}", request.getMethod(), request.getRequestURI(), e.getMessage());
        return respond(HttpStatus.GONE, UPLOAD_GONE, request);
    }

    /**
     * The engine refused the request (its 400 or 413): too large stays a 413, anything else is a 422 with the
     * engine's reason, which names what it did not accept.
     */
    @ExceptionHandler(EngineRequestException.class)
    public ResponseEntity<ErrorResponse> engineRefused(EngineRequestException e, HttpServletRequest request) {
        log.warn("{} {}: the engine refused the request: {} {}", request.getMethod(), request.getRequestURI(),
            e.error().code(), e.error().message());
        if (e.error().code() == EngineErrorCode.FILE_TOO_LARGE) {
            return respond(HttpStatus.PAYLOAD_TOO_LARGE, e.error().message(), request);
        }
        return respond(HttpStatus.UNPROCESSABLE_ENTITY, e.error().message(), request);
    }

    /** The engine rejected the file with validation messages (its 422): a 422 that quotes the first of them. */
    @ExceptionHandler(EngineRejection.class)
    public ResponseEntity<ErrorResponse> engineRejected(EngineRejection e, HttpServletRequest request) {
        log.warn("{} {}: {}", request.getMethod(), request.getRequestURI(), e.getMessage());
        String first = e.messages().stream().map(ValidationMessage::getMessage).filter(StringUtils::hasText)
            .findFirst().orElse(null);
        return respond(HttpStatus.UNPROCESSABLE_ENTITY, first == null ? e.getMessage() : ENGINE_REJECTED + first,
            request);
    }

    /**
     * An I/O failure in a controller: the common JSON shape instead of Spring Boot's default error body. A client
     * that went away while the response was written gets no answer, and is logged at DEBUG only (Spring's own
     * {@link AsyncRequestNotUsableException} is already answered so by {@link ResponseEntityExceptionHandler}).
     */
    @ExceptionHandler(IOException.class)
    @Nullable
    public ResponseEntity<ErrorResponse> ioFailed(IOException e, HttpServletRequest request) {
        if (clientGone(e)) {
            log.debug("{} {}: the client went away: {}", request.getMethod(), request.getRequestURI(), e.toString());
            return null;
        }
        log.error("{} {}: I/O failure", request.getMethod(), request.getRequestURI(), e);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, IO_FAILED, request);
    }

    /** Whether the exception, or one of its causes, says that the client closed the connection. */
    static boolean clientGone(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof AsyncRequestNotUsableException
                || t.getClass().getSimpleName().equals("ClientAbortException")) {
                return true;
            }
            String message = t.getMessage();
            if (t instanceof IOException && message != null
                && (message.contains("Broken pipe") || message.contains("Connection reset by peer"))) {
                return true;
            }
        }
        return false;
    }

    @ExceptionHandler(StorageFullException.class)
    public ResponseEntity<ErrorResponse> storageFull(StorageFullException e, HttpServletRequest request) {
        return respond(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage(), request);
    }

    /**
     * A parameter outside its constraints, e.g. {@code maxErrors=501}: 400 with the common JSON shape, naming the
     * parameter and the constraint.
     */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
        HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        StringBuilder message = new StringBuilder();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            String name = result.getMethodParameter().getParameterName();
            RequestParam param = result.getMethodParameter().getParameterAnnotation(RequestParam.class);
            if (param != null && !param.name().isEmpty()) {
                name = param.name();
            }
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                if (!message.isEmpty()) {
                    message.append(' ');
                }
                message.append("Invalid value for parameter '").append(name).append("': ")
                    .append(error.getDefaultMessage()).append('.');
            }
        }
        if (message.isEmpty()) {
            message.append("Invalid request parameters.");
        }
        HttpStatus badRequest = HttpStatus.BAD_REQUEST;
        String path = request instanceof ServletWebRequest swr ? swr.getRequest().getRequestURI() : null;
        HttpHeaders out = new HttpHeaders();
        out.putAll(headers);
        out.setContentType(MediaType.APPLICATION_JSON);
        return new ResponseEntity<>(new ErrorResponse(badRequest, badRequest.getReasonPhrase(), message.toString(),
            path), out, badRequest);
    }

    /** Keeps the status of standard exceptions; the body is the common JSON shape with a short message. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body, HttpHeaders headers,
        HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        String message;
        if (ex instanceof MaxUploadSizeExceededException) {
            message = TOO_LARGE;
        } else if (ex instanceof TypeMismatchException tm) {
            message = "Invalid value for parameter '" + tm.getPropertyName() + "'.";
        } else if (ex instanceof ResponseStatusException rse && rse.getReason() != null) {
            message = rse.getReason();
        } else if (ex instanceof MissingServletRequestPartException || ex instanceof MissingServletRequestParameterException) {
            message = ex.getMessage();
        } else {
            message = status.getReasonPhrase();
        }
        String path = request instanceof ServletWebRequest swr ? swr.getRequest().getRequestURI() : null;
        HttpHeaders out = new HttpHeaders();
        out.putAll(headers);
        out.setContentType(MediaType.APPLICATION_JSON);
        return new ResponseEntity<>(new ErrorResponse(status, status.getReasonPhrase(), message, path), out, status);
    }

    static ResponseEntity<ErrorResponse> respond(HttpStatus status, @Nullable String message,
        HttpServletRequest request) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
            .body(new ErrorResponse(status, status.getReasonPhrase(), message, request.getRequestURI()));
    }

    /**
     * Some errors happen before a handler is chosen, so the advice above never sees them: an oversized upload
     * (multipart parsing), a path with no endpoint, and a method an endpoint does not support. This resolver answers
     * them as JSON for {@code /rest/**} only; other paths keep their behaviour.
     */
    @Component
    @Order(Ordered.HIGHEST_PRECEDENCE)
    static class RestPathErrorResolver implements HandlerExceptionResolver {

        static final String NO_ENDPOINT = "There is no endpoint at this path.";
        static final String METHOD_NOT_ALLOWED = "This endpoint does not support the request method.";

        private final ObjectMapper mapper;

        RestPathErrorResolver(ObjectMapper mapper) {
            this.mapper = mapper;
        }

        @Override
        @Nullable
        public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
            @Nullable Object handler, Exception ex) {
            if (!request.getRequestURI().startsWith(request.getContextPath() + "/rest/")) {
                return null;
            }
            if (ex instanceof MaxUploadSizeExceededException) {
                return write(request, response, HttpStatus.PAYLOAD_TOO_LARGE, TOO_LARGE);
            }
            if (ex instanceof NoResourceFoundException || ex instanceof NoHandlerFoundException) {
                return write(request, response, HttpStatus.NOT_FOUND, NO_ENDPOINT);
            }
            if (ex instanceof HttpRequestMethodNotSupportedException notSupported) {
                Set<HttpMethod> allowed = notSupported.getSupportedHttpMethods();
                if (allowed != null && !allowed.isEmpty()) {
                    response.setHeader(HttpHeaders.ALLOW, StringUtils.collectionToCommaDelimitedString(allowed));
                }
                return write(request, response, HttpStatus.METHOD_NOT_ALLOWED, METHOD_NOT_ALLOWED);
            }
            return null;
        }

        private ModelAndView write(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
            String message) {
            response.setStatus(status.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            try {
                mapper.writeValue(response.getWriter(),
                    new ErrorResponse(status, status.getReasonPhrase(), message, request.getRequestURI()));
            } catch (IOException e) {
                log.warn("Could not write the {} response", status.value(), e);
            }
            return new ModelAndView();
        }
    }
}
