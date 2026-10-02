package com.sharebox.sharebox_api.modules.movies;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Optional;

@Component
public class TmdbClient {

    private final RestClient restClient;
    private final String apiKey;

    public TmdbClient(RestClient.Builder restClientBuilder,
                       @Value("${app.tmdb.base-url}") String baseUrl,
                       @Value("${app.tmdb.api-key}") String apiKey) {
        this.restClient = restClientBuilder.baseUrl(baseUrl).build();
        this.apiKey = apiKey;
    }

    public TmdbSearchResponse search(String query, int tmdbPage) {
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
        }
    }
}
