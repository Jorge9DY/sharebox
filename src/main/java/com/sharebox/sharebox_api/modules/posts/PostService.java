package com.sharebox.sharebox_api.modules.posts;

import com.sharebox.sharebox_api.modules.groups.Group;
import com.sharebox.sharebox_api.modules.groups.GroupService;
import com.sharebox.sharebox_api.modules.movies.Movie;
import com.sharebox.sharebox_api.modules.movies.MovieDto;
import com.sharebox.sharebox_api.modules.movies.MovieService;
import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.modules.users.UserSummaryDto;
import com.sharebox.sharebox_api.shared.security.GroupAuthorizationService;
import com.sharebox.sharebox_api.shared.web.PageResponse;
import com.sharebox.sharebox_api.shared.web.ResourceNotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PostService {

    private final PostRepository postRepository;
    private final GroupService groupService;
    private final MovieService movieService;
    private final GroupAuthorizationService groupAuthorizationService;
    private final ApplicationEventPublisher eventPublisher;

    public PostService(PostRepository postRepository, GroupService groupService,
                        MovieService movieService, GroupAuthorizationService groupAuthorizationService,
                        ApplicationEventPublisher eventPublisher) {
        this.postRepository = postRepository;
        this.groupService = groupService;
        this.movieService = movieService;
        this.groupAuthorizationService = groupAuthorizationService;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public PostDto create(Long groupId, CreatePostRequest request, User author) {
        groupAuthorizationService.requireActiveMember(groupId, author.getId());

        Group group = groupService.getGroupOrThrow(groupId);

        Movie movie = movieService.findOrCreateByTmdbId(request.tmdbId());

        if (postRepository.existsByGroupIdAndAuthorIdAndMovieId(groupId, author.getId(), movie.getId())) {
            throw new DuplicatePostException("Ya se publicó esta película en este grupo.");
        }

        Post post = postRepository.save(new Post(group, author, movie, request.description()));
        return toDto(post);
    }

    public PageResponse<PostDto> listForGroup(Long groupId, Long currentUserId, Pageable pageable) {
        groupAuthorizationService.requireActiveMember(groupId, currentUserId);
        return PageResponse.from(postRepository.findPostRowsForGroup(groupId, currentUserId, pageable).map(this::toDto));
    }

    public PostDto getById(Long groupId, Long postId, Long currentUserId) {
        groupAuthorizationService.requireActiveMember(groupId, currentUserId);
        PostRow row = postRepository.findPostRow(postId, groupId, currentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("No existe ningún post con id " + postId + " en el grupo " + groupId));
        return toDto(row);
    }

    /**
     * Punto de acceso para otros módulos que necesiten el Post completo para mutarlo
     * (p. ej. RatingService, para actualizar avgRating/ratingCount dentro de su propia transacción).
     * Bloquea la fila hasta el final de esa transacción: sin el bloqueo, dos votos simultáneos leerían los mismos
     * agregados y el segundo en guardar borraría el efecto del primero.
     */
    public Post getPostForUpdateOrThrow(Long postId) {
        return postRepository.findByIdForUpdate(postId)
                .orElseThrow(() -> new ResourceNotFoundException("No existe ningún post con id " + postId));
    }

    @Transactional
    public void delete(Long groupId, Long postId, Long currentUserId) {
        groupAuthorizationService.requireActiveMember(groupId, currentUserId);

        // Bloqueado como al puntuar: un voto que llegue durante el borrado no puede sumar estrellas que ya no existen.
        Post post = postRepository.findByIdForUpdate(postId)
                .filter(p -> p.getGroup().getId().equals(groupId))
                .orElseThrow(() -> new ResourceNotFoundException("No existe ningún post con id " + postId + " en el grupo " + groupId));

        if (!post.getAuthor().getId().equals(currentUserId)) {
            groupAuthorizationService.requireAdmin(groupId, currentUserId);
        }

        // ANTES de borrar: sus ratings aún existen (después los borra ON DELETE CASCADE) y quien escuche
        // el evento puede usarlos. Los listeners se ejecutan aquí mismo, dentro de esta transacción.
        eventPublisher.publishEvent(new PostDeletingEvent(post.getId(), groupId, post.getAuthor().getId()));
        postRepository.delete(post);
    }

    private PostDto toDto(Post post) {
        MovieDto movie = new MovieDto(post.getMovie().getId(), post.getMovie().getTmdbId(),
                post.getMovie().getTitle(), post.getMovie().getPosterUrl(), post.getMovie().getYear());
        UserSummaryDto author = new UserSummaryDto(post.getAuthor().getId(), post.getAuthor().getUsername());
        return new PostDto(post.getId(), movie, author, post.getDescription(), post.getAvgRating(),
                post.getRatingCount(), null, post.getCreatedAt());
    }

    private PostDto toDto(PostRow row) {
        MovieDto movie = new MovieDto(row.movieId(), row.movieTmdbId(), row.movieTitle(), row.moviePosterUrl(), row.movieYear());
        UserSummaryDto author = new UserSummaryDto(row.authorId(), row.authorUsername());
        Integer myRating = row.myRating() == null ? null : row.myRating().intValue();
        return new PostDto(row.postId(), movie, author, row.description(), row.avgRating(), row.ratingCount(), myRating, row.createdAt());
    }
}
