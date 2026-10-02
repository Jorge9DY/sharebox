package com.sharebox.sharebox_api.modules.posts;

import com.sharebox.sharebox_api.modules.movies.MovieDto;
import com.sharebox.sharebox_api.modules.users.UserSummaryDto;

import java.time.Instant;

public record PostDto(Long id, MovieDto movie, UserSummaryDto author, String description,
                       Double avgRating, Integer ratingCount, Integer myRating, Instant createdAt) {
}
