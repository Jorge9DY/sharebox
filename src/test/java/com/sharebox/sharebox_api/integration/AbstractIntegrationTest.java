package com.sharebox.sharebox_api.integration;

import com.jayway.jsonpath.JsonPath;
import com.sharebox.sharebox_api.modules.movies.TmdbClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Base de todos los tests de integración: aplicación completa (seguridad incluida) contra el Postgres de
 * TestcontainersConfiguration.
 * <p>
 * Toda la configuración del contexto vive AQUÍ y no en cada clase: Spring reutiliza el contexto (y con él
 * el contenedor) entre clases de test con exactamente la misma configuración. Un @MockitoBean distinto en
 * una subclase crearía otro contexto y arrancaría otro contenedor.
 * <p>
 * Los tests comparten la base de datos y no la limpian: cada uno crea sus propios datos con nombres únicos.
 */
@SpringBootTest(properties = "app.jwt.secret=test-only-secret-key-at-least-32-bytes-long")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public abstract class AbstractIntegrationTest {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    /** Ningún test llama a la API real de TMDb (ni necesita la key): cualquier llamada devuelve vacío. */
    @MockitoBean
    protected TmdbClient tmdbClient;

    @Autowired
    protected MockMvc mockMvc;

    /** Nombre único dentro de esta ejecución (la base de datos se comparte entre tests). */
    protected String unique(String prefix) {
        return prefix + SEQUENCE.incrementAndGet();
    }

    protected String emailOf(String username) {
        return username + "@example.com";
    }

    /** Registra un usuario por la API real y devuelve su JWT. */
    protected String registerAndGetToken(String username) throws Exception {
        String body = """
                {"email":"%s","username":"%s","password":"password123"}""".formatted(emailOf(username), username);
        String response = mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.token");
    }
}
