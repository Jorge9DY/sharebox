package com.sharebox.sharebox_api.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * El límite de login por HTTP, con la aplicación completa. El LoginAttemptLimiter es un bean compartido por
 * todos los tests de integración: cada test usa su propia IP para no contar intentos de otros tests.
 */
class LoginRateLimitIntegrationTest extends AbstractIntegrationTest {

    private MockHttpServletRequestBuilder login(String email, String password, String ip) {
        return post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password))
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                });
    }

    @Test
    void cincoFallos_yElSextoIntentoResponde429_inclusoConLaPasswordCorrecta() throws Exception {
        String user = unique("bruta");
        registerAndGetToken(user);
        String ip = "198.51.100.10";

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(login(emailOf(user), "incorrecta", ip))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error").value("INVALID_CREDENTIALS"));
        }

        // La contraseña correcta tampoco entra: si entrara, el atacante sabría que ha acertado
        mockMvc.perform(login(emailOf(user), "password123", ip))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "900"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.error").value("TOO_MANY_LOGIN_ATTEMPTS"))
                .andExpect(jsonPath("$.message").value(containsString("900 segundos")))
                .andExpect(jsonPath("$.path").value("/api/auth/login"));
    }

    @Test
    void elBloqueoDeUnaCuenta_noAfectaAOtroUsuarioDesdeOtraIp() throws Exception {
        String victima = unique("victima");
        String otro = unique("otro");
        registerAndGetToken(victima);
        registerAndGetToken(otro);

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(login(emailOf(victima), "incorrecta", "198.51.100.20"));
        }

        mockMvc.perform(login(emailOf(otro), "password123", "198.51.100.21"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").exists());
    }

    @Test
    void unLoginCorrectoReiniciaLosFallosDeEsaCuenta() throws Exception {
        String user = unique("despistado");
        registerAndGetToken(user);
        String ip = "198.51.100.30";

        for (int i = 0; i < 4; i++) {
            mockMvc.perform(login(emailOf(user), "incorrecta", ip)).andExpect(status().isUnauthorized());
        }
        mockMvc.perform(login(emailOf(user), "password123", ip)).andExpect(status().isOk());

        // Vuelve a tener 5 intentos: el cuarto y quinto fallo nuevos siguen siendo 401, no 429
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(login(emailOf(user), "incorrecta", ip)).andExpect(status().isUnauthorized());
        }
    }
}
