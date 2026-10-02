package com.sharebox.sharebox_api.modules.posts;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreatePostRequest(
        @NotNull Long tmdbId,
        @Size(max = 1000) String description) {
}
