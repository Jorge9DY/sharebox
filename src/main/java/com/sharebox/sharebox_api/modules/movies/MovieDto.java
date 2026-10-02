package com.sharebox.sharebox_api.modules.movies;

public record MovieDto(Long id, Long tmdbId, String title, String posterUrl, Integer year) {
}
