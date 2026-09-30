package com.sharebox.sharebox_api.modules.auth;

import com.sharebox.sharebox_api.shared.web.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidCredentialsException extends ApiException {

    public InvalidCredentialsException() {
        super(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email o contraseña incorrectos.");
    }
}
