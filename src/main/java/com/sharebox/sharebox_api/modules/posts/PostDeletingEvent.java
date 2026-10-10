package com.sharebox.sharebox_api.modules.posts;

/**
 * Se publica justo ANTES de borrar un post, dentro de la misma transacción. Permite que otros módulos
 * reaccionen (p. ej. ratings resta las estrellas del post al autor) sin que posts tenga que conocerlos:
 * ratings ya depende de posts, y que posts dependiera de ratings crearía una dependencia circular.
 */
public record PostDeletingEvent(Long postId, Long groupId, Long authorId) {
}
