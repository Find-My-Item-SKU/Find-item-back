package com.capstone.findmyitem.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
        T data,
        ApiMeta meta
) {
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(data, ApiMeta.now());
    }

    public static <T> ApiResponse<T> ok(T data, ApiMeta meta) {
        return new ApiResponse<>(data, meta);
    }
}
