package com.tvmonitoring.backend.security;

public final class RequestBodyTooLargeException extends RuntimeException {
    public RequestBodyTooLargeException() {
        super("Request body is too large.");
    }
}
