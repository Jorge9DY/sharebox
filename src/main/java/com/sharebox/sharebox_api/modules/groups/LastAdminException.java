package com.sharebox.sharebox_api.modules.groups;

import com.sharebox.sharebox_api.shared.web.ApiException;
import org.springframework.http.HttpStatus;

public class LastAdminException extends ApiException {

    public LastAdminException() {
        super(HttpStatus.CONFLICT, "LAST_ADMIN",
                "No se puede degradar ni expulsar al único administrador del grupo: promociona antes a otro miembro.");
    }
}
