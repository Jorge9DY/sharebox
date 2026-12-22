package com.sharebox.sharebox_api.shared.web;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Documentación OpenAPI (servida en /v3/api-docs y navegable en /swagger-ui.html).
 * <p>
 * Lo común a toda la API vive aquí y no repetido en cada controller: datos generales, el esquema de
 * seguridad Bearer JWT, las respuestas de error reutilizables (todas con el formato ErrorResponse de la
 * sección 10 de docs/PROJECT_SPEC.md) y un personalizador que añade a cada operación los errores que comparten todas.
 * Los controllers solo declaran lo específico de cada endpoint (403, 404, 409, 429).
 */
@Configuration
public class OpenApiConfig {

    static final String BEARER_AUTH = "bearerAuth";

    /** Rutas sin autenticación: sin candado en Swagger UI y sin respuesta 401 genérica. */
    private static final List<String> PUBLIC_PATH_PREFIXES = List.of("/api/auth/", "/api/health");

    private static final String DESCRIPTION = """
            Backend of **Sharebox**, a social network where groups of friends share the movies they have \
            watched, rate each other's posts from 1 to 5 stars and compete in a per-group ranking.

            **How to try it here:** call `POST /api/auth/register` (or `/login`), copy the `token` from the \
            response, click **Authorize** and paste it. Every other endpoint requires that JWT.

            **Errors** always use the same JSON body (`ErrorResponse`): `timestamp`, `status`, `error` \
            (a stable machine-readable code such as `DUPLICATE_POST` or `LAST_ADMIN`), a human-readable \
            `message` (in Spanish) and `path`.

            Movie data comes from [TMDB](https://www.themoviedb.org). This product uses the TMDB API but is \
            not endorsed or certified by TMDB.""";

    @Bean
    OpenAPI shareboxOpenApi() {
        Components components = new Components()
                .addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("JWT returned by /api/auth/register or /api/auth/login (valid for 60 minutes)."))
                .addResponses("BadRequest", error("Invalid request: validation error, malformed JSON or invalid parameter."))
                .addResponses("Unauthorized", error("Not authenticated: missing, invalid or expired JWT."))
                .addResponses("Forbidden", error("Authenticated but not allowed (e.g. not an active member or not an admin of the group)."))
                .addResponses("NotFound", error("The requested resource does not exist."))
                .addResponses("Conflict", error("The operation conflicts with the current state (duplicate, last admin...)."))
                .addResponses("TooManyRequests", error("Too many failed login attempts. See the Retry-After header (seconds)."))
                .addResponses("BadGateway", error("The movie catalogue (TMDB) is not available."))
                .addResponses("InternalError", error("Unexpected server error."));

        // El esquema de ErrorResponse se registra explícitamente: ningún controller lo devuelve, solo los errores.
        ModelConverters.getInstance().read(ErrorResponse.class).forEach(components::addSchemas);

        return new OpenAPI()
                .info(new Info().title("Sharebox API").version("1.0.0").description(DESCRIPTION))
                .components(components)
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH)); // por defecto, todo requiere JWT
    }

    @Bean
    OpenApiCustomizer commonResponsesCustomizer() {
        return openApi -> openApi.getPaths().forEach((path, pathItem) -> pathItem.readOperations().forEach(operation -> {
            boolean isPublic = PUBLIC_PATH_PREFIXES.stream().anyMatch(path::startsWith);
            if (isPublic) {
                operation.setSecurity(List.of()); // anula el requisito global de JWT
            } else {
                operation.getResponses().putIfAbsent("401", ref("Unauthorized"));
            }
            boolean hasInput = operation.getRequestBody() != null
                    || (operation.getParameters() != null && !operation.getParameters().isEmpty());
            if (hasInput) {
                operation.getResponses().putIfAbsent("400", ref("BadRequest"));
            }
            operation.getResponses().putIfAbsent("500", ref("InternalError"));
        }));
    }

    private static ApiResponse error(String description) {
        Schema<?> errorSchema = new Schema<>().$ref("#/components/schemas/ErrorResponse");
        return new ApiResponse()
                .description(description)
                .content(new Content().addMediaType("application/json", new MediaType().schema(errorSchema)));
    }

    private static ApiResponse ref(String responseName) {
        return new ApiResponse().$ref("#/components/responses/" + responseName);
    }
}
