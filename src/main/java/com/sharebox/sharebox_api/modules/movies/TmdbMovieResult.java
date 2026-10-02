package com.sharebox.sharebox_api.modules.movies;

import com.fasterxml.jackson.annotation.JsonProperty;

record TmdbMovieResult(
        Long id,
        String title,
        @JsonProperty("poster_path") String posterPath,
        @JsonProperty("release_date") String releaseDate) {
}
