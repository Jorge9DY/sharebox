package com.sharebox.sharebox_api.shared.web;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;

    protected ApiException(HttpStatus status, String errorCode, String message) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    /** Cabeceras HTTP adicionales para la respuesta de error. Por defecto ninguna; una subclase puede añadirlas. */
    public HttpHeaders getHeaders() {
        return new HttpHeaders();
    }
}
