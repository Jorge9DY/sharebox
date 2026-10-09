package com.sharebox.sharebox_api.modules.movies;

import com.sharebox.sharebox_api.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Movies", description = "Movie catalogue, proxied from TMDB.")
@RestController
@RequestMapping("/api/movies")
public class MovieController {

    private final MovieService movieService;

    public MovieController(MovieService movieService) {
        this.movieService = movieService;
    }

    @Operation(summary = "Search movies on TMDB",
            description = "Returns 20 results per page (fixed by TMDB). Use a result's tmdbId to publish it in a group.")
    @GetMapping("/search")
    public PageResponse<MovieDto> search(@Parameter(description = "Text to search for", example = "matrix") @RequestParam String q,
                                         @Parameter(description = "Zero-based page index") @RequestParam(defaultValue = "0") int page) {
        return movieService.search(q, page);
    }
}
