package com.selassies.table.dto;

import java.time.Instant;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Error body used by every endpoint")
public record ApiError(Instant timestamp, int status, String error, String message,
                       @Schema(description = "Problems with individual input fields, by field or header name")
                       Map<String, String> fields,
                       @Schema(description = "Structured data about the request; only present on 409, "
                               + "where it holds the requested slot")
                       @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Object> details) {
}