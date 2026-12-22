package com.sharebox.sharebox_api.modules.movies;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Optional;

@Component
public class TmdbClient {

    private static final Logger log = LoggerFactory.getLogger(TmdbClient.class);

    private final RestClient restClient;
    private final String apiKey;

    public TmdbClient(RestClient.Builder restClientBuilder,
                       @Value("${app.tmdb.base-url}") String baseUrl,
                       @Value("${app.tmdb.api-key}") String apiKey) {
        this.restClient = restClientBuilder.baseUrl(baseUrl).build();
        this.apiKey = apiKey;
    }

    public TmdbSearchResponse search(String query, int tmdbPage) {
        try {
            return restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/search/movie")
                            .queryParam("api_key", apiKey)
                            .queryParam("query", query)
                            .queryParam("page", tmdbPage)
                            .queryParam("language", "es-ES")
                            .build())
                    .retrieve()
                    .body(TmdbSearchResponse.class);
        } catch (RestClientException ex) {
            throw unavailable(ex);
        }
    }

    public Optional<TmdbMovieResult> getById(Long tmdbId) {
        try {
            TmdbMovieResult result = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/movie/{id}")
                            .queryParam("api_key", apiKey)
                            .queryParam("language", "es-ES")
                            .build(tmdbId))
                    .retrieve()
                    .body(TmdbMovieResult.class);
            return Optional.ofNullable(result);
        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();
        } catch (RestClientException ex) {
            throw unavailable(ex);
        }
    }

    /** Solo se registra el tipo de fallo: el mensaje original podría incluir la URL, que lleva la API key. */
    private MovieProviderUnavailableException unavailable(RestClientException ex) {
        String reason = ex instanceof RestClientResponseException response
                ? "HTTP " + response.getStatusCode().value()
                : ex.getClass().getSimpleName();
        log.warn("TMDb no disponible: {}", reason);
        return new MovieProviderUnavailableException();
    }
}
