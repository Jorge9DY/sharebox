package com.sharebox.sharebox_api.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contrato de la documentación OpenAPI generada por springdoc: si alguien añade un endpoint y lo documenta
 * mal (sin respuesta de éxito, o con una referencia rota), este test falla en la CI.
 */
class ApiDocsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JsonMapper jsonMapper;

    private JsonNode spec;

    @BeforeEach
    void loadSpec() throws Exception {
        String json = mockMvc.perform(get("/v3/api-docs")) // sin token: la documentación es pública
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        spec = jsonMapper.readTree(json);
    }

    @Test
    void swaggerUi_esAccesibleSinToken() throws Exception {
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    void laEspecificacion_tieneDatosGeneralesYEsquemaDeSeguridadJwt() {
        assertThat(spec.at("/info/title").asString()).isEqualTo("Sharebox API");
        assertThat(spec.at("/components/securitySchemes/bearerAuth/scheme").asString()).isEqualTo("bearer");
        assertThat(spec.at("/components/schemas/ErrorResponse").isMissingNode()).isFalse();
    }

    @Test
    void cadaOperacion_documentaUnaRespuestaDeExito() {
        List<String> withoutSuccess = new ArrayList<>();
        forEachOperation((name, operation) -> {
            boolean hasSuccess = operation.get("responses").propertyNames().stream().anyMatch(code -> code.startsWith("2"));
            if (!hasSuccess) {
                withoutSuccess.add(name);
            }
        });
        assertThat(withoutSuccess).as("operaciones sin respuesta 2xx").isEmpty();
    }

    @Test
    void soloAuthYHealthSonPublicas_elRestoDocumentaEl401() {
        List<String> publicOps = new ArrayList<>();
        List<String> protectedWithout401 = new ArrayList<>();
        forEachOperation((name, operation) -> {
            boolean isPublic = operation.has("security") && operation.get("security").isEmpty();
            if (isPublic) {
                publicOps.add(name);
            } else if (!operation.get("responses").has("401")) {
                protectedWithout401.add(name);
            }
        });
        assertThat(publicOps).containsExactlyInAnyOrder(
                "POST /api/auth/register", "POST /api/auth/login", "GET /api/health");
        assertThat(protectedWithout401).isEmpty();
    }

    @Test
    void ningunaReferencia$ref_estaRota() {
        List<String> broken = new ArrayList<>();
        collectRefs(spec, broken);
        assertThat(broken).as("$ref que no apuntan a nada").isEmpty();
    }

    private void forEachOperation(java.util.function.BiConsumer<String, JsonNode> action) {
        for (Map.Entry<String, JsonNode> path : spec.get("paths").properties()) {
            for (Map.Entry<String, JsonNode> operation : path.getValue().properties()) {
                action.accept(operation.getKey().toUpperCase() + " " + path.getKey(), operation.getValue());
            }
        }
    }

    private void collectRefs(JsonNode node, List<String> broken) {
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> field : node.properties()) {
                if (field.getKey().equals("$ref")) {
                    String ref = field.getValue().asString();
                    if (spec.at(ref.substring(1)).isMissingNode()) { // "#/components/..." -> "/components/..."
                        broken.add(ref);
                    }
                } else {
                    collectRefs(field.getValue(), broken);
                }
            }
        } else if (node.isArray()) {
            node.forEach(child -> collectRefs(child, broken));
        }
    }
}
