package com.sharebox.sharebox_api.shared.security;

import com.sharebox.sharebox_api.shared.web.ApiException;
import org.springframework.http.HttpStatus;

public class InsufficientRoleException extends ApiException {

    public InsufficientRoleException(String message) {
        super(HttpStatus.FORBIDDEN, "INSUFFICIENT_ROLE", message);
    }
}
