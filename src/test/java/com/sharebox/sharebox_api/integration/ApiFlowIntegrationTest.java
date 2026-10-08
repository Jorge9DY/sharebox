package com.sharebox.sharebox_api.integration;

import com.jayway.jsonpath.JsonPath;
import com.sharebox.sharebox_api.modules.movies.Movie;
import com.sharebox.sharebox_api.modules.movies.MovieRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Recorre la API como lo haría un cliente real: HTTP + JSON + seguridad JWT + servicios + Postgres.
 */
class ApiFlowIntegrationTest extends AbstractIntegrationTest {

    private static final long MATRIX_TMDB_ID = 603L;

    @Autowired
    private MovieRepository movieRepository;

    @Test
    void flujoCompleto_registroGrupoPublicacionPuntuacionYRanking() throws Exception {
        String ana = unique("ana");
        String beto = unique("beto");
        String anaToken = registerAndGetToken(ana);
        String betoToken = registerAndGetToken(beto);

        // Ana crea un grupo (queda como ADMIN) e invita a Beto
        String groupJson = mockMvc.perform(post("/api/groups").header(HttpHeaders.AUTHORIZATION, "Bearer " + anaToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Cinefilos\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long groupId = JsonPath.<Number>read(groupJson, "$.id").longValue();

        mockMvc.perform(post("/api/groups/{id}/invite", groupId).header(HttpHeaders.AUTHORIZATION, "Bearer " + anaToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"%s\"}".formatted(emailOf(beto))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("MEMBER"));

        // La película ya está en la caché local: find-or-create la encuentra sin llamar a TMDb
        if (movieRepository.findByTmdbId(MATRIX_TMDB_ID).isEmpty()) {
            movieRepository.save(new Movie(MATRIX_TMDB_ID, "The Matrix", null, 1999));
        }

        // Beto publica, Ana puntúa
        String postJson = mockMvc.perform(post("/api/groups/{id}/posts", groupId).header(HttpHeaders.AUTHORIZATION, "Bearer " + betoToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"tmdbId\":%d,\"description\":\"Obra maestra\"}".formatted(MATRIX_TMDB_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movie.title").value("The Matrix"))
                .andReturn().getResponse().getContentAsString();
        long postId = JsonPath.<Number>read(postJson, "$.id").longValue();

        mockMvc.perform(post("/api/posts/{id}/ratings", postId).header(HttpHeaders.AUTHORIZATION, "Bearer " + anaToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stars\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avgRating").value(4.0))
                .andExpect(jsonPath("$.ratingCount").value(1))
                .andExpect(jsonPath("$.myRating").value(4));

        // El ranking refleja el total_score actualizado de forma incremental
        mockMvc.perform(get("/api/groups/{id}/ranking", groupId).header(HttpHeaders.AUTHORIZATION, "Bearer " + anaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].position").value(1))
                .andExpect(jsonPath("$.content[0].user.username").value(beto))
                .andExpect(jsonPath("$.content[0].totalScore").value(4))
                .andExpect(jsonPath("$.content[1].totalScore").value(0));

        // Garantía de aislamiento: nada de este flujo ha salido a la API real de TMDb
        verify(tmdbClient, never()).getById(any());
        verify(tmdbClient, never()).search(any(), anyInt());
    }

    @Test
    void sinToken_responde401ConFormatoJson() throws Exception {
        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.path").value("/api/users/me"));
    }

    @Test
    void conTokenInvalido_responde401() throws Exception {
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer esto.no.es-un-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
    }

    @Test
    void conTokenValido_accedeASuPerfil() throws Exception {
        String carla = unique("carla");
        String token = registerAndGetToken(carla);

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(carla));
    }

    @Test
    void miembroDeOtroGrupo_noPuedeVerlo_403() throws Exception {
        String dueno = registerAndGetToken(unique("dueno"));
        String ajeno = registerAndGetToken(unique("ajeno"));
        String groupJson = mockMvc.perform(post("/api/groups").header(HttpHeaders.AUTHORIZATION, "Bearer " + dueno)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Privado\"}"))
                .andReturn().getResponse().getContentAsString();
        long groupId = JsonPath.<Number>read(groupJson, "$.id").longValue();

        mockMvc.perform(get("/api/groups/{id}", groupId).header(HttpHeaders.AUTHORIZATION, "Bearer " + ajeno))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("NOT_GROUP_MEMBER"));
    }
}
