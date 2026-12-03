package com.woori.childasset.global.web;

/** Success envelope {@code {"data": ...}} of docs/api-spec.md §1. */
public record ApiResponse<T>(T data) {
    public static <T> ApiResponse<T> of(T data) {
        return new ApiResponse<>(data);
    }
}
