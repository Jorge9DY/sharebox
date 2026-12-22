package com.sharebox.sharebox_api.modules.movies;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/** Cómo traduce el cliente los fallos de TMDb, con un servidor HTTP simulado. */
class TmdbClientTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final TmdbClient tmdbClient = new TmdbClient(builder, "https://tmdb.example/3", "clave-de-test");

    @Test
    void search_siTmdbFalla_lanzaMovieProviderUnavailable() {
        server.expect(anything()).andRespond(withServerError());

        assertThatThrownBy(() -> tmdbClient.search("matrix", 1))
                .isInstanceOf(MovieProviderUnavailableException.class)
                .hasMessageNotContaining("clave-de-test");
    }

    @Test
    void getById_siLaApiKeyNoEsValida_lanzaMovieProviderUnavailable() {
        server.expect(anything()).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> tmdbClient.getById(603L)).isInstanceOf(MovieProviderUnavailableException.class);
    }

    @Test
    void getById_siLaPeliculaNoExiste_devuelveVacio() {
        server.expect(anything()).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(tmdbClient.getById(1L)).isEmpty();
    }
}
