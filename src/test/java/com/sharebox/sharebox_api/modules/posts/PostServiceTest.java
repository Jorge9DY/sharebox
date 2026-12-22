package com.sharebox.sharebox_api.modules.posts;

import com.sharebox.sharebox_api.modules.groups.Group;
import com.sharebox.sharebox_api.modules.groups.GroupService;
import com.sharebox.sharebox_api.modules.movies.Movie;
import com.sharebox.sharebox_api.modules.movies.MovieService;
import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.shared.security.GroupAuthorizationService;
import com.sharebox.sharebox_api.shared.security.InsufficientRoleException;
import com.sharebox.sharebox_api.shared.security.NotGroupMemberException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostServiceTest {

    @Mock
    private PostRepository postRepository;

    @Mock
    private GroupService groupService;

    @Mock
    private MovieService movieService;

    @Mock
    private GroupAuthorizationService groupAuthorizationService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private PostService postService;

    private User userWithId(long id, String username) {
        User user = new User(username + "@example.com", username, "hashed");
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    private Group groupWithId(long id) {
        Group group = new Group("Cinefilos", userWithId(100L, "owner"));
        ReflectionTestUtils.setField(group, "id", id);
        return group;
    }

    private Movie movieWithId(long id) {
        Movie movie = new Movie(603L, "The Matrix", null, 1999);
        ReflectionTestUtils.setField(movie, "id", id);
        return movie;
    }

    @Test
    void create_conPeliculaNuevaYSinDuplicado_creaPost() {
        User author = userWithId(1L, "ana");
        Group group = groupWithId(10L);
        Movie movie = movieWithId(5L);

        when(groupService.getGroupOrThrow(10L)).thenReturn(group);
        when(movieService.findOrCreateByTmdbId(603L)).thenReturn(movie);
        when(postRepository.existsByGroupIdAndAuthorIdAndMovieId(10L, 1L, 5L)).thenReturn(false);
        when(postRepository.save(any(Post.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PostDto dto = postService.create(10L, new CreatePostRequest(603L, "Genial"), author);

        assertThat(dto.movie().tmdbId()).isEqualTo(603L);
        assertThat(dto.author().username()).isEqualTo("ana");
        assertThat(dto.description()).isEqualTo("Genial");
        assertThat(dto.myRating()).isNull();
    }

    @Test
    void create_conPeliculaYaPublicadaEnElGrupo_lanzaExcepcion() {
        User author = userWithId(1L, "ana");
        Group group = groupWithId(10L);
        Movie movie = movieWithId(5L);

        when(groupService.getGroupOrThrow(10L)).thenReturn(group);
        when(movieService.findOrCreateByTmdbId(603L)).thenReturn(movie);
        when(postRepository.existsByGroupIdAndAuthorIdAndMovieId(10L, 1L, 5L)).thenReturn(true);

        assertThatThrownBy(() -> postService.create(10L, new CreatePostRequest(603L, "Genial"), author))
                .isInstanceOf(DuplicatePostException.class);
    }

    @Test
    void create_siNoEsMiembroActivo_lanzaExcepcionYNoLlegaATmdb() {
        User author = userWithId(1L, "ana");
        doThrow(new NotGroupMemberException("no eres miembro")).when(groupAuthorizationService).requireActiveMember(10L, 1L);

        assertThatThrownBy(() -> postService.create(10L, new CreatePostRequest(603L, "Genial"), author))
                .isInstanceOf(NotGroupMemberException.class);

        verify(movieService, never()).findOrCreateByTmdbId(any());
    }

    @Test
    void delete_comoAutor_noComprueebaRolDeAdmin() {
        User author = userWithId(1L, "ana");
        Post post = new Post(groupWithId(10L), author, movieWithId(5L), "desc");
        ReflectionTestUtils.setField(post, "id", 50L);

        when(postRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(post));

        postService.delete(10L, 50L, 1L);

        verify(groupAuthorizationService, never()).requireAdmin(any(), any());
        verify(postRepository).delete(post);
    }

    @Test
    void delete_publicaElEventoANTESDeBorrar_paraQueLosRatingsSiganExistiendo() {
        User author = userWithId(1L, "ana");
        Post post = new Post(groupWithId(10L), author, movieWithId(5L), "desc");
        ReflectionTestUtils.setField(post, "id", 50L);
        when(postRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(post));

        postService.delete(10L, 50L, 1L);

        InOrder order = inOrder(eventPublisher, postRepository);
        order.verify(eventPublisher).publishEvent(new PostDeletingEvent(50L, 10L, 1L));
        order.verify(postRepository).delete(post);
    }

    @Test
    void delete_comoAdminNoAutor_borraElPost() {
        User author = userWithId(1L, "ana");
        Post post = new Post(groupWithId(10L), author, movieWithId(5L), "desc");
        ReflectionTestUtils.setField(post, "id", 50L);

        when(postRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(post));

        postService.delete(10L, 50L, 2L);

        verify(groupAuthorizationService).requireAdmin(10L, 2L);
        verify(postRepository).delete(post);
    }

    @Test
    void delete_comoNoAutorNiAdmin_lanzaExcepcionYNoBorra() {
        User author = userWithId(1L, "ana");
        Post post = new Post(groupWithId(10L), author, movieWithId(5L), "desc");
        ReflectionTestUtils.setField(post, "id", 50L);

        when(postRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(post));
        doThrow(new InsufficientRoleException("no eres admin")).when(groupAuthorizationService).requireAdmin(10L, 2L);

        assertThatThrownBy(() -> postService.delete(10L, 50L, 2L))
                .isInstanceOf(InsufficientRoleException.class);

        verify(postRepository, never()).delete(any());
        verify(eventPublisher, never()).publishEvent(any()); // sin borrado, nadie debe restar estrellas
    }
}
