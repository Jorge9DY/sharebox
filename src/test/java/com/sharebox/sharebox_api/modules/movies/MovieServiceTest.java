package com.sharebox.sharebox_api.modules.movies;

import com.sharebox.sharebox_api.shared.web.PageResponse;
import com.sharebox.sharebox_api.shared.web.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MovieServiceTest {

    @Mock
    private MovieRepository movieRepository;

    @Mock
    private TmdbClient tmdbClient;

    @InjectMocks
    private MovieService movieService;

    @Test
    void search_mapeaResultadosDeTmdbAMovieDtoConIdNulo() {
        TmdbMovieResult result = new TmdbMovieResult(603L, "The Matrix", "/poster.jpg", "1999-03-30");
        when(tmdbClient.search("matrix", 1)).thenReturn(new TmdbSearchResponse(List.of(result), 1));

        PageResponse<MovieDto> response = movieService.search("matrix", 0);

        assertThat(response.content()).hasSize(1);
        MovieDto dto = response.content().get(0);
        assertThat(dto.id()).isNull();
        assertThat(dto.tmdbId()).isEqualTo(603L);
        assertThat(dto.title()).isEqualTo("The Matrix");
        assertThat(dto.posterUrl()).isEqualTo("https://image.tmdb.org/t/p/w500/poster.jpg");
        assertThat(dto.year()).isEqualTo(1999);
        assertThat(response.totalElements()).isEqualTo(1);
    }

    @Test
    void findOrCreateByTmdbId_siYaEstaCacheada_noLlamaATmdb() {
        Movie cached = new Movie(603L, "The Matrix", null, 1999);
        when(movieRepository.findByTmdbId(603L)).thenReturn(Optional.of(cached));

        Movie result = movieService.findOrCreateByTmdbId(603L);

        assertThat(result).isSameAs(cached);
        verify(tmdbClient, never()).getById(any());
    }

    @Test
    void findOrCreateByTmdbId_siNoEstaCacheada_laCreaDesdeTmdb() {
        when(movieRepository.findByTmdbId(603L)).thenReturn(Optional.empty());
        when(tmdbClient.getById(603L))
                .thenReturn(Optional.of(new TmdbMovieResult(603L, "The Matrix", "/poster.jpg", "1999-03-30")));
        when(movieRepository.save(any(Movie.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Movie result = movieService.findOrCreateByTmdbId(603L);

        assertThat(result.getTmdbId()).isEqualTo(603L);
        assertThat(result.getTitle()).isEqualTo("The Matrix");
        assertThat(result.getPosterUrl()).isEqualTo("https://image.tmdb.org/t/p/w500/poster.jpg");
        assertThat(result.getYear()).isEqualTo(1999);
    }

    @Test
    void findOrCreateByTmdbId_siTmdbIdNoExisteEnTmdb_lanzaExcepcion() {
        when(movieRepository.findByTmdbId(999L)).thenReturn(Optional.empty());
        when(tmdbClient.getById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> movieService.findOrCreateByTmdbId(999L))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
