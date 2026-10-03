package com.sharebox.sharebox_api.modules.ratings;

import com.sharebox.sharebox_api.modules.groups.Group;
import com.sharebox.sharebox_api.modules.groups.GroupMember;
import com.sharebox.sharebox_api.modules.groups.GroupMemberService;
import com.sharebox.sharebox_api.modules.groups.GroupRole;
import com.sharebox.sharebox_api.modules.groups.MemberStatus;
import com.sharebox.sharebox_api.modules.movies.Movie;
import com.sharebox.sharebox_api.modules.posts.Post;
import com.sharebox.sharebox_api.modules.posts.PostService;
import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.shared.security.GroupAuthorizationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RatingServiceTest {

    @Mock
    private RatingRepository ratingRepository;

    @Mock
    private PostService postService;

    @Mock
    private GroupMemberService groupMemberService;

    @Mock
    private GroupAuthorizationService groupAuthorizationService;

    @InjectMocks
    private RatingService ratingService;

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

    private Post postWithState(long postId, User author, double avgRating, int ratingCount) {
        Post post = new Post(groupWithId(10L), author, movieWithId(5L), "desc");
        ReflectionTestUtils.setField(post, "id", postId);
        post.applyAggregates(avgRating, ratingCount);
        return post;
    }

    private GroupMember membershipWithScore(int totalScore) {
        GroupMember membership = new GroupMember(groupWithId(10L), userWithId(1L, "autor"), GroupRole.MEMBER);
        membership.addToScore(totalScore);
        return membership;
    }

    @Test
    void rate_primeraVezQuePuntuaElPost_insertaYRecalculaCorrectamente() {
        User author = userWithId(1L, "autor");
        User rater = userWithId(2L, "votante");
        Post post = postWithState(50L, author, 4.0, 2); // media actual 4.0 con 2 votos
        GroupMember authorMembership = membershipWithScore(10);

        when(postService.getPostEntityOrThrow(50L)).thenReturn(post);
        when(groupMemberService.getMembershipOrThrow(10L, 1L)).thenReturn(authorMembership);
        when(ratingRepository.findByPostIdAndRaterUserId(50L, 2L)).thenReturn(Optional.empty());

        Long groupId = ratingService.rate(50L, new RateRequest(5), rater);

        assertThat(groupId).isEqualTo(10L);
        assertThat(post.getRatingCount()).isEqualTo(3);
        assertThat(post.getAvgRating()).isEqualTo((4.0 * 2 + 5) / 3);
        assertThat(authorMembership.getTotalScore()).isEqualTo(15); // 10 + 5
        verify(ratingRepository).save(any(Rating.class));
    }

    @Test
    void rate_cuandoElAutorFueExpulsado_sigueActualizandoSuTotalScore() {
        User author = userWithId(1L, "autor");
        User rater = userWithId(2L, "votante");
        Post post = postWithState(50L, author, 0.0, 0);
        GroupMember authorMembership = membershipWithScore(10);
        authorMembership.markRemoved(); // soft delete: la fila y su score se conservan

        when(postService.getPostEntityOrThrow(50L)).thenReturn(post);
        when(groupMemberService.getMembershipOrThrow(10L, 1L)).thenReturn(authorMembership);
        when(ratingRepository.findByPostIdAndRaterUserId(50L, 2L)).thenReturn(Optional.empty());

        ratingService.rate(50L, new RateRequest(4), rater);

        assertThat(authorMembership.getTotalScore()).isEqualTo(14);
        assertThat(authorMembership.getStatus()).isEqualTo(MemberStatus.REMOVED);
    }

    @Test
    void rate_editandoUnaPuntuacionYaDada_actualizaMediaSinCambiarRatingCount() {
        User author = userWithId(1L, "autor");
        User rater = userWithId(2L, "votante");
        Post post = postWithState(50L, author, 4.0, 2); // p.ej. votos 3 y 5
        GroupMember authorMembership = membershipWithScore(10);
        Rating existing = new Rating(post, rater, (short) 3); // el votante había puesto un 3

        when(postService.getPostEntityOrThrow(50L)).thenReturn(post);
        when(groupMemberService.getMembershipOrThrow(10L, 1L)).thenReturn(authorMembership);
        when(ratingRepository.findByPostIdAndRaterUserId(50L, 2L)).thenReturn(Optional.of(existing));

        ratingService.rate(50L, new RateRequest(5), rater); // cambia su voto de 3 a 5

        assertThat(post.getRatingCount()).isEqualTo(2); // NO cambia en un update
        assertThat(post.getAvgRating()).isEqualTo(5.0); // ((4.0*2) - 3 + 5) / 2
        assertThat(authorMembership.getTotalScore()).isEqualTo(12); // 10 + (5 - 3)
        assertThat(existing.getStars()).isEqualTo((short) 5);
        verify(ratingRepository, never()).save(any());
    }

    @Test
    void rate_sobreElPropioPost_lanzaExcepcionYNoModificaNada() {
        User author = userWithId(1L, "autor");
        Post post = postWithState(50L, author, 4.0, 2);

        when(postService.getPostEntityOrThrow(50L)).thenReturn(post);

        assertThatThrownBy(() -> ratingService.rate(50L, new RateRequest(5), author))
                .isInstanceOf(SelfRatingNotAllowedException.class);

        assertThat(post.getRatingCount()).isEqualTo(2);
        assertThat(post.getAvgRating()).isEqualTo(4.0);
        verify(groupMemberService, never()).getMembershipOrThrow(any(), any());
    }

    @Test
    void deleteRating_ultimaPuntuacionDelPost_reseteaLaMediaACero() {
        User author = userWithId(1L, "autor");
        User rater = userWithId(2L, "votante");
        Post post = postWithState(50L, author, 5.0, 1); // una sola puntuación, de 5 estrellas
        GroupMember authorMembership = membershipWithScore(5);
        Rating rating = new Rating(post, rater, (short) 5);

        when(postService.getPostEntityOrThrow(50L)).thenReturn(post);
        when(ratingRepository.findByPostIdAndRaterUserId(50L, 2L)).thenReturn(Optional.of(rating));
        when(groupMemberService.getMembershipOrThrow(10L, 1L)).thenReturn(authorMembership);

        ratingService.deleteRating(50L, rater);

        assertThat(post.getRatingCount()).isEqualTo(0);
        assertThat(post.getAvgRating()).isEqualTo(0.0); // evita division por cero
        assertThat(authorMembership.getTotalScore()).isEqualTo(0);
        verify(ratingRepository).delete(rating);
    }

    @Test
    void deleteRating_conOtrasPuntuacionesRestantes_recalculaLaMedia() {
        User author = userWithId(1L, "autor");
        User rater = userWithId(2L, "votante");
        Post post = postWithState(50L, author, 4.0, 2); // votos 3 y 5
        GroupMember authorMembership = membershipWithScore(8);
        Rating rating = new Rating(post, rater, (short) 3); // se borra el voto de 3

        when(postService.getPostEntityOrThrow(50L)).thenReturn(post);
        when(ratingRepository.findByPostIdAndRaterUserId(50L, 2L)).thenReturn(Optional.of(rating));
        when(groupMemberService.getMembershipOrThrow(10L, 1L)).thenReturn(authorMembership);

        ratingService.deleteRating(50L, rater);

        assertThat(post.getRatingCount()).isEqualTo(1);
        assertThat(post.getAvgRating()).isEqualTo(5.0); // queda el voto de 5
        assertThat(authorMembership.getTotalScore()).isEqualTo(5); // 8 - 3
    }
}
