package com.sharebox.sharebox_api.modules.auth;

import com.sharebox.sharebox_api.shared.web.ApiException;
import org.springframework.http.HttpStatus;

public class UsernameAlreadyInUseException extends ApiException {

    public UsernameAlreadyInUseException(String username) {
        super(HttpStatus.CONFLICT, "USERNAME_ALREADY_IN_USE", "El nombre de usuario " + username + " ya está en uso.");
    }
}
