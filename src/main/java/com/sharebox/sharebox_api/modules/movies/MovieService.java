package com.sharebox.sharebox_api.modules.movies;

import com.sharebox.sharebox_api.shared.web.PageResponse;
import com.sharebox.sharebox_api.shared.web.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class MovieService {

    /**
     * TMDb no permite configurar el tamaño de página de /search/movie: siempre son 20 resultados.
     */
    private static final int TMDB_PAGE_SIZE = 20;
    private static final String POSTER_BASE_URL = "https://image.tmdb.org/t/p/w500";

    private final MovieRepository movieRepository;
    private final TmdbClient tmdbClient;

    public MovieService(MovieRepository movieRepository, TmdbClient tmdbClient) {
        this.movieRepository = movieRepository;
        this.tmdbClient = tmdbClient;
    }

    public PageResponse<MovieDto> search(String query, int page) {
        TmdbSearchResponse response = tmdbClient.search(query, page + 1); // TMDb pagina desde 1, nosotros desde 0
        List<MovieDto> content = response.results().stream()
                .map(this::toSearchResultDto)
                .toList();
        return new PageResponse<>(content, page, TMDB_PAGE_SIZE, response.totalResults());
    }

    @Transactional
    public Movie findOrCreateByTmdbId(Long tmdbId) {
        return movieRepository.findByTmdbId(tmdbId)
                .orElseGet(() -> createFromTmdb(tmdbId));
    }

    private Movie createFromTmdb(Long tmdbId) {
        TmdbMovieResult details = tmdbClient.getById(tmdbId)
                .orElseThrow(() -> new ResourceNotFoundException("No existe ninguna película en TMDb con id " + tmdbId));

        Movie movie = new Movie(tmdbId, details.title(), toPosterUrl(details.posterPath()), extractYear(details.releaseDate()));
        return movieRepository.save(movie);
    }

    private MovieDto toSearchResultDto(TmdbMovieResult result) {
        // id = null: todavía no está cacheada en nuestra tabla movies, solo pasa a existir con findOrCreateByTmdbId
        return new MovieDto(null, result.id(), result.title(), toPosterUrl(result.posterPath()), extractYear(result.releaseDate()));
    }

    private String toPosterUrl(String posterPath) {
        return posterPath == null ? null : POSTER_BASE_URL + posterPath;
    }

    private Integer extractYear(String releaseDate) {
        if (releaseDate == null || releaseDate.isBlank()) {
            return null;
        }
        return Integer.valueOf(releaseDate.substring(0, 4));
    }
}
