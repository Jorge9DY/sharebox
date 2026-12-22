package com.sharebox.sharebox_api.modules.movies;

import com.sharebox.sharebox_api.shared.web.ApiException;
import org.springframework.http.HttpStatus;

/** TMDb no responde o rechaza la petición: el fallo es de un servicio externo (502), no de esta API (500). */
public class MovieProviderUnavailableException extends ApiException {

    public MovieProviderUnavailableException() {
        super(HttpStatus.BAD_GATEWAY, "MOVIE_PROVIDER_UNAVAILABLE",
                "El catálogo de películas no está disponible ahora mismo. Inténtalo de nuevo más tarde.");
    }
}
