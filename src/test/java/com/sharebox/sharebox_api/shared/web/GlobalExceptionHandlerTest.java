package com.sharebox.sharebox_api.shared.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Comprueba el contrato de error (docs/PROJECT_SPEC.md, sección 10) sin base de datos ni seguridad: MockMvc monta solo un
 * controller de prueba y el GlobalExceptionHandler real.
 */
class GlobalExceptionHandlerTest {

    enum Color { RED, BLUE }

    record ColorRequest(@NotNull Color color) {
    }

    @RestController
    static class TestController {

        @PostMapping("/test/body")
        public String body(@Valid @RequestBody ColorRequest request) {
            return "ok";
        }

        @GetMapping("/test/items/{id}")
        public String item(@PathVariable Long id) {
            return "ok";
        }

        @GetMapping("/test/search")
        public String search(@RequestParam String q) {
            return "ok";
        }

        @GetMapping("/test/not-found")
        public String notFound() {
            throw new ResourceNotFoundException("No existe ningún grupo con id 7");
        }

        @GetMapping("/test/bug")
        public String bug() {
            throw new IllegalStateException("detalle interno que no debe llegar al cliente");
        }
    }

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    void jsonMalformado_responde400ConNuestroFormato() throws Exception {
        mockMvc.perform(post("/test/body").contentType(MediaType.APPLICATION_JSON).content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.path").value("/test/body"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void valorDeEnumInexistente_responde400() throws Exception {
        mockMvc.perform(post("/test/body").contentType(MediaType.APPLICATION_JSON).content("{\"color\":\"GREEN\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("MALFORMED_REQUEST"));
    }

    @Test
    void campoObligatorioAusente_sigueRespondiendoValidationError() throws Exception {
        mockMvc.perform(post("/test/body").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value(containsString("color")));
    }

    @Test
    void pathVariableDeTipoIncorrecto_responde400() throws Exception {
        mockMvc.perform(get("/test/items/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.message").value(containsString("'abc'")));
    }

    @Test
    void parametroObligatorioAusente_responde400() throws Exception {
        mockMvc.perform(get("/test/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("MISSING_PARAMETER"))
                .andExpect(jsonPath("$.message").value(containsString("'q'")));
    }

    @Test
    void metodoNoPermitido_responde405ConservandoLaCabeceraAllow() throws Exception {
        mockMvc.perform(delete("/test/search"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error").value("METHOD_NOT_ALLOWED"))
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("GET")));
    }

    @Test
    void contentTypeNoSoportado_responde415() throws Exception {
        mockMvc.perform(post("/test/body").contentType(MediaType.TEXT_PLAIN).content("hola"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void excepcionDeDominio_mantieneSuCodigoYMensaje() throws Exception {
        mockMvc.perform(get("/test/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("No existe ningún grupo con id 7"));
    }

    @Test
    void errorInesperado_responde500SinFiltrarDetallesInternos() throws Exception {
        mockMvc.perform(get("/test/bug"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value(not(containsString("detalle interno"))));
    }
}
