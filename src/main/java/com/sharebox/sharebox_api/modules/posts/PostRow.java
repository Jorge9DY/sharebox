package com.sharebox.sharebox_api.modules.posts;

import java.time.Instant;

/**
 * Proyección plana para la query JPQL de listado (ver PostRepository): el constructor de una
 * "SELECT NEW" solo admite campos individuales, no objetos de entidad completos, así que esta
 * fila intermedia se reensambla en PostDto (con MovieDto/UserSummaryDto anidados) en PostService.
 */
record PostRow(
        Long postId,
        Long movieId,
        Long movieTmdbId,
        String movieTitle,
        String moviePosterUrl,
        Integer movieYear,
        Long authorId,
        String authorUsername,
        String description,
        Double avgRating,
        Integer ratingCount,
        Short myRating,
        Instant createdAt) {
}
