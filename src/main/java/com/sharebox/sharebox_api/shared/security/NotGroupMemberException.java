package com.sharebox.sharebox_api.shared.security;

import com.sharebox.sharebox_api.shared.web.ApiException;
import org.springframework.http.HttpStatus;

public class NotGroupMemberException extends ApiException {

    public NotGroupMemberException(String message) {
        super(HttpStatus.FORBIDDEN, "NOT_GROUP_MEMBER", message);
    }
}
