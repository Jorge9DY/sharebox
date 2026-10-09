package com.sharebox.sharebox_api.modules.auth;

import com.sharebox.sharebox_api.shared.web.ApiException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

public class TooManyLoginAttemptsException extends ApiException {

    private final long retryAfterSeconds;

    public TooManyLoginAttemptsException(long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_LOGIN_ATTEMPTS",
                "Demasiados intentos de inicio de sesión fallidos. Vuelve a intentarlo en " + retryAfterSeconds + " segundos.");
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    /** Retry-After (RFC 9110): segundos hasta que caduque la ventana que provoca el bloqueo. */
    @Override
    public HttpHeaders getHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        return headers;
    }
}
