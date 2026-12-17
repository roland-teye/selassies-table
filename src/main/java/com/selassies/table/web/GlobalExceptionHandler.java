package com.selassies.table.web;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.selassies.table.exception.BusinessRuleException;
import com.selassies.table.exception.InvalidRequestException;
import com.selassies.table.exception.NotFoundException;
import com.selassies.table.exception.SlotUnavailableException;

import io.swagger.v3.oas.annotations.media.Schema;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @Schema(description = "Error body used by every endpoint")
    public record ApiError(Instant timestamp, int status, String error, String message,
                        @Schema(description = "Problems with individual input fields, by field or header name")
                        Map<String, String> fields,
                        @Schema(description = "Structured data about the request; only present on 409, "
                                + "where it holds the requested slot")
                        @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Object> details) {}


    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ApiError> notFound(NotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), Map.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> invalid(MethodArgumentNotValidException ex) {
        Map<String, String> fields = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(f -> fields.put(f.getField(),
            f.isBindingFailure() ? "has the wrong format" : f.getDefaultMessage()));
        return build(HttpStatus.BAD_REQUEST, "Invalid request", fields);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiError> missingHeader(MissingRequestHeaderException ex) {
        return build(HttpStatus.BAD_REQUEST, "Invalid request", Map.of(ex.getHeaderName(), "header is required"));
    }

    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<ApiError> invalidRequest(InvalidRequestException ex) {
        return build(HttpStatus.BAD_REQUEST, "Invalid request", Map.of(ex.getField(), ex.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException ex) {
        return build(HttpStatus.BAD_REQUEST, "Request body is missing or is not valid JSON", Map.of());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> typeMismatch(MethodArgumentTypeMismatchException ex) {
        return build(HttpStatus.BAD_REQUEST, "Invalid request", Map.of(ex.getName(), "has the wrong format"));
    }

    @ExceptionHandler(SlotUnavailableException.class)
    public ResponseEntity<ApiError> slotTaken(SlotUnavailableException ex) {
        Map<String, Object> slot = new LinkedHashMap<>();
        slot.put("tableId", ex.getTableId());
        slot.put("date", ex.getDate().toString());
        slot.put("time", ex.getTime().toString());
        slot.put("partySize", ex.getPartySize());
        return build(HttpStatus.CONFLICT, ex.getMessage(), Map.of(), slot);
    }

    @ExceptionHandler(BusinessRuleException.class)
    public ResponseEntity<ApiError> businessRule(BusinessRuleException ex) {
        return build(HttpStatus.UNPROCESSABLE_CONTENT, "Reservation cannot be made",
                Map.of(ex.getField(), ex.getMessage()));
    }

    private ResponseEntity<ApiError> build(HttpStatus status, String message, Map<String, String> fields) {
        return build(status, message, fields, null);
    }

    private ResponseEntity<ApiError> build(HttpStatus status, String message, Map<String, String> fields,
                                           Map<String, Object> details) {
        return ResponseEntity.status(status)
                .body(new ApiError(Instant.now(), status.value(), status.getReasonPhrase(), message, fields, details));
    }
}