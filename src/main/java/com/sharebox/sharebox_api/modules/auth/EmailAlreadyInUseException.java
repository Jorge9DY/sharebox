package com.sharebox.sharebox_api.modules.auth;

import com.sharebox.sharebox_api.shared.web.ApiException;
import org.springframework.http.HttpStatus;

public class EmailAlreadyInUseException extends ApiException {

    public EmailAlreadyInUseException(String email) {
        super(HttpStatus.CONFLICT, "EMAIL_ALREADY_IN_USE", "El email " + email + " ya está registrado.");
    }
}
