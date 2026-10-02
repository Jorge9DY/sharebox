package com.sharebox.sharebox_api.modules.movies;

import com.sharebox.sharebox_api.shared.web.PageResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/movies")
public class MovieController {

    private final MovieService movieService;

    public MovieController(MovieService movieService) {
        this.movieService = movieService;
    }

    @GetMapping("/search")
    public PageResponse<MovieDto> search(@RequestParam String q, @RequestParam(defaultValue = "0") int page) {
        return movieService.search(q, page);
    }
}
