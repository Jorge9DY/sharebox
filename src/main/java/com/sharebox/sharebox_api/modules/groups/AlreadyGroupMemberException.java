package com.sharebox.sharebox_api.modules.groups;

import com.sharebox.sharebox_api.shared.web.ApiException;
import org.springframework.http.HttpStatus;

public class AlreadyGroupMemberException extends ApiException {

    public AlreadyGroupMemberException(String email) {
        super(HttpStatus.CONFLICT, "ALREADY_GROUP_MEMBER", "El usuario con email " + email + " ya es miembro de este grupo.");
    }
}
