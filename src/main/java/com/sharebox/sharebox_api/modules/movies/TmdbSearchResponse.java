package com.sharebox.sharebox_api.modules.movies;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

record TmdbSearchResponse(
        List<TmdbMovieResult> results,
        @JsonProperty("total_results") int totalResults) {
}
