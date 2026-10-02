package com.sharebox.sharebox_api.modules.ratings;

import com.sharebox.sharebox_api.shared.web.ApiException;
import org.springframework.http.HttpStatus;

public class SelfRatingNotAllowedException extends ApiException {

    public SelfRatingNotAllowedException(String message) {
        super(HttpStatus.FORBIDDEN, "SELF_RATING_NOT_ALLOWED", message);
    }
}
