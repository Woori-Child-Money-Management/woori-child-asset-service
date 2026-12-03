package com.woori.childasset.global.web;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Error envelope of docs/api-spec.md §1. Details never carry secrets or raw financial data. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ErrorResponse(String code, String message, Map<String, Object> details, String traceId) {}
