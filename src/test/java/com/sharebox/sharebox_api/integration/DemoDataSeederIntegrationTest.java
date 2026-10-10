package com.sharebox.sharebox_api.integration;

import com.jayway.jsonpath.JsonPath;
import com.sharebox.sharebox_api.demo.DemoDataSeeder;
import com.sharebox.sharebox_api.modules.auth.AuthService;
import com.sharebox.sharebox_api.modules.groups.GroupMemberService;
import com.sharebox.sharebox_api.modules.groups.GroupService;
import com.sharebox.sharebox_api.modules.movies.Movie;
import com.sharebox.sharebox_api.modules.movies.MovieRepository;
import com.sharebox.sharebox_api.modules.posts.PostService;
import com.sharebox.sharebox_api.modules.ratings.RatingService;
import com.sharebox.sharebox_api.modules.users.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * El seeder de la demo, con los servicios y la base de datos reales. No se activa el perfil "demo" (crearía
 * otro contexto y otro contenedor): se construye a mano con los beans del contexto compartido y se llama a seed().
 * TMDb está mockeado (devuelve vacío), así que 4 de las 5 películas se siembran antes en la caché local y la
 * quinta (Pulp Fiction, 680) ejercita el camino "TMDb no disponible -> se omite ese post".
 */
class DemoDataSeederIntegrationTest extends AbstractIntegrationTest {

    @Autowired private AuthService authService;
    @Autowired private UserRepository userRepository;
    @Autowired private GroupService groupService;
    @Autowired private GroupMemberService groupMemberService;
    @Autowired private PostService postService;
    @Autowired private RatingService ratingService;
    @Autowired private MovieRepository movieRepository;

    @Test
    void sembrarLaDemo_creaDatosCoherentes_conUsuarioDemoSinPrivilegios_yEsIdempotente() throws Exception {
        cacheMovie(603, "The Matrix");
        cacheMovie(129, "El viaje de Chihiro");
        cacheMovie(194, "Amélie");
        cacheMovie(27205, "Origen");
        DemoDataSeeder seeder = new DemoDataSeeder(authService, userRepository, groupService,
                groupMemberService, postService, ratingService);

        seeder.seed();

        // El usuario demo entra con las credenciales públicas
        String token = loginDemo();
        String groups = getJson("/api/groups", token);
        assertThat(JsonPath.<List<String>>read(groups, "$.content[*].name")).contains(DemoDataSeeder.GROUP_NAME);
        long groupId = JsonPath.<Number>read(groups, "$.content[0].id").longValue();

        // 4 posts: Pulp Fiction se omitió porque "TMDb" no respondió
        assertThat(JsonPath.<Integer>read(getJson("/api/groups/" + groupId + "/posts", token), "$.totalElements")).isEqualTo(4);

        // Ranking calculado por la lógica real: suma de estrellas recibidas
        Map<String, Integer> scores = new HashMap<>();
        String ranking = getJson("/api/groups/" + groupId + "/ranking", token);
        List<String> names = JsonPath.read(ranking, "$.content[*].user.username");
        List<Integer> totals = JsonPath.read(ranking, "$.content[*].totalScore");
        for (int i = 0; i < names.size(); i++) {
            scores.put(names.get(i), totals.get(i));
        }
        assertThat(scores).containsExactlyInAnyOrderEntriesOf(Map.of("ana", 14, "beto", 14, "demo", 12, "carla", 7));

        // demo es MEMBER: no puede borrar el grupo (las credenciales son públicas)
        String members = getJson("/api/groups/" + groupId + "/members", token);
        assertThat(JsonPath.<List<String>>read(members, "$.content[?(@.username=='demo')].role")).containsExactly("MEMBER");
        assertThat(JsonPath.<List<String>>read(members, "$.content[?(@.username=='carla')].role")).containsExactly("ADMIN");
        mockMvc.perform(delete("/api/groups/{id}", groupId).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden());

        // Un segundo arranque no duplica nada
        seeder.seed();
        assertThat(JsonPath.<Integer>read(getJson("/api/groups/" + groupId + "/posts", token), "$.totalElements")).isEqualTo(4);
        assertThat(JsonPath.<Integer>read(getJson("/api/groups/" + groupId + "/members", token), "$.totalElements")).isEqualTo(4);

        // Lo que pasó en producción: TMDb falló la primera vez. Cuando vuelve a estar disponible, el siguiente
        // arranque completa SOLO lo que faltaba (el post de Pulp Fiction con sus puntuaciones).
        cacheMovie(680, "Pulp Fiction");
        seeder.seed();
        assertThat(JsonPath.<Integer>read(getJson("/api/groups/" + groupId + "/posts", token), "$.totalElements")).isEqualTo(5);
        assertThat(scoreOf(groupId, token, "ana")).isEqualTo(21); // 14 + (4 + 3)
        assertThat(JsonPath.<Integer>read(getJson("/api/groups/" + groupId + "/members", token), "$.totalElements")).isEqualTo(4);
    }

    private int scoreOf(long groupId, String token, String username) throws Exception {
        List<Integer> scores = JsonPath.read(getJson("/api/groups/" + groupId + "/ranking", token),
                "$.content[?(@.user.username=='%s')].totalScore".formatted(username));
        return scores.getFirst();
    }

    private void cacheMovie(long tmdbId, String title) {
        if (movieRepository.findByTmdbId(tmdbId).isEmpty()) {
            movieRepository.save(new Movie(tmdbId, title, null, null));
        }
    }

    private String loginDemo() throws Exception {
        String body = "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(DemoDataSeeder.DEMO_EMAIL, DemoDataSeeder.DEMO_PASSWORD);
        String response = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)
                        .with(request -> {
                            request.setRemoteAddr("198.51.100.150");
                            return request;
                        }))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.token");
    }

    private String getJson(String path, String token) throws Exception {
        return mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }
}
