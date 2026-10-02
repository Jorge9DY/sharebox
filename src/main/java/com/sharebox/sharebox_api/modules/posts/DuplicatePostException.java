package com.sharebox.sharebox_api.modules.posts;

import com.sharebox.sharebox_api.shared.web.ApiException;
import org.springframework.http.HttpStatus;

public class DuplicatePostException extends ApiException {

    public DuplicatePostException(String message) {
        super(HttpStatus.CONFLICT, "DUPLICATE_POST", message);
    }
}
