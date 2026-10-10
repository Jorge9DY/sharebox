package com.sharebox.sharebox_api.integration;

import com.jayway.jsonpath.JsonPath;
import com.sharebox.sharebox_api.modules.movies.Movie;
import com.sharebox.sharebox_api.modules.movies.MovieRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Invariante de la Fase 7: total_score = suma de las estrellas recibidas en los posts del grupo.
 * Al borrar un post, sus ratings desaparecen (ON DELETE CASCADE) y el autor debe perder esas estrellas.
 */
class PostDeletionScoreIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MovieRepository movieRepository;

    @Test
    void borrarUnPostPuntuado_restaSusEstrellasDelTotalScoreDelAutor() throws Exception {
        String owner = unique("dueno");
        String author = unique("autor");
        String rater = unique("votante");
        String ownerToken = registerAndGetToken(owner);
        String authorToken = registerAndGetToken(author);
        String raterToken = registerAndGetToken(rater);

        long groupId = idOf(mockMvc.perform(post("/api/groups").header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Borrados\"}")).andReturn().getResponse().getContentAsString());
        invite(groupId, ownerToken, author);
        invite(groupId, ownerToken, rater);
        if (movieRepository.findByTmdbId(603L).isEmpty()) {
            movieRepository.save(new Movie(603L, "The Matrix", null, 1999));
        }

        long postId = idOf(mockMvc.perform(post("/api/groups/{id}/posts", groupId).header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"tmdbId\":603}")).andReturn().getResponse().getContentAsString());
        rate(postId, ownerToken, 4);
        rate(postId, raterToken, 5);
        assertThat(totalScoreOf(groupId, ownerToken, author)).isEqualTo(9);

        mockMvc.perform(delete("/api/groups/{g}/posts/{p}", groupId, postId).header(HttpHeaders.AUTHORIZATION, "Bearer " + authorToken))
                .andExpect(status().isNoContent());

        assertThat(totalScoreOf(groupId, ownerToken, author)).isZero();
    }

    private void invite(long groupId, String adminToken, String username) throws Exception {
        mockMvc.perform(post("/api/groups/{id}/invite", groupId).header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"%s\"}".formatted(emailOf(username))))
                .andExpect(status().isOk());
    }

    private void rate(long postId, String token, int stars) throws Exception {
        mockMvc.perform(post("/api/posts/{id}/ratings", postId).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stars\":%d}".formatted(stars)))
                .andExpect(status().isOk());
    }

    private int totalScoreOf(long groupId, String token, String username) throws Exception {
        String members = mockMvc.perform(get("/api/groups/{id}/members", groupId).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andReturn().getResponse().getContentAsString();
        List<Integer> scores = JsonPath.read(members, "$.content[?(@.username=='%s')].totalScore".formatted(username));
        return scores.getFirst();
    }

    private long idOf(String json) {
        return JsonPath.<Number>read(json, "$.id").longValue();
    }
}
