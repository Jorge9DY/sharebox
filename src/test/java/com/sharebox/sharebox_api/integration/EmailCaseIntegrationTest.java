package com.sharebox.sharebox_api.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Las mayúsculas del email no distinguen cuentas, ni al entrar ni al registrarse. */
class EmailCaseIntegrationTest extends AbstractIntegrationTest {

    @Test
    void mismoEmailConMayusculas_entraEnLaMismaCuenta_yNoSePuedeRegistrarDosVeces() throws Exception {
        String username = unique("mayusculas");
        registerAndGetToken(username);
        String upperCaseEmail = emailOf(username).toUpperCase();

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(upperCaseEmail)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").exists());

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"username\":\"%s\",\"password\":\"password123\"}"
                                .formatted(upperCaseEmail, unique("otra"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("EMAIL_ALREADY_IN_USE"));
    }
}
