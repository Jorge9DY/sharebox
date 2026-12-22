package com.sharebox.sharebox_api.integration;

import com.sharebox.sharebox_api.modules.auth.AuthService;
import com.sharebox.sharebox_api.modules.auth.RegisterRequest;
import com.sharebox.sharebox_api.modules.groups.CreateGroupRequest;
import com.sharebox.sharebox_api.modules.groups.GroupMemberRepository;
import com.sharebox.sharebox_api.modules.groups.GroupMemberService;
import com.sharebox.sharebox_api.modules.groups.GroupService;
import com.sharebox.sharebox_api.modules.groups.InviteMemberRequest;
import com.sharebox.sharebox_api.modules.movies.Movie;
import com.sharebox.sharebox_api.modules.movies.MovieRepository;
import com.sharebox.sharebox_api.modules.posts.CreatePostRequest;
import com.sharebox.sharebox_api.modules.posts.PostDto;
import com.sharebox.sharebox_api.modules.posts.PostService;
import com.sharebox.sharebox_api.modules.ratings.RateRequest;
import com.sharebox.sharebox_api.modules.ratings.RatingService;
import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.modules.users.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Varios miembros puntúan a la vez dos posts del mismo autor, contra Postgres real. Sin los bloqueos de
 * RatingService se pierden votos: la media, el recuento o el total_score del autor no cuadran con los ratings.
 */
class RatingConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final int RATERS = 8;
    private static final int STARS = 4;

    @Autowired private AuthService authService;
    @Autowired private UserRepository userRepository;
    @Autowired private GroupService groupService;
    @Autowired private GroupMemberService groupMemberService;
    @Autowired private GroupMemberRepository groupMemberRepository;
    @Autowired private MovieRepository movieRepository;
    @Autowired private PostService postService;
    @Autowired private RatingService ratingService;

    @Test
    void votosSimultaneos_noSePierdeNinguno() throws Exception {
        User author = newUser(unique("autora"));
        Long groupId = groupService.create(new CreateGroupRequest("votos"), author).id();
        List<Long> postIds = List.of(newPost(groupId, author, 900_001L), newPost(groupId, author, 900_002L));

        List<User> raters = new ArrayList<>();
        for (int i = 0; i < RATERS; i++) {
            User rater = newUser(unique("vota"));
            groupMemberService.invite(groupId, new InviteMemberRequest(rater.getEmail()), author.getId());
            raters.add(rater);
        }

        ExecutorService pool = Executors.newFixedThreadPool(RATERS);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> votes = new ArrayList<>();
            for (User rater : raters) {
                votes.add(pool.submit(() -> {
                    start.await();
                    for (Long postId : postIds) {
                        ratingService.rate(postId, new RateRequest(STARS), rater);
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> vote : votes) {
                vote.get(); // relanza cualquier error de los hilos
            }
        } finally {
            pool.shutdownNow();
        }

        for (Long postId : postIds) {
            PostDto post = postService.getById(groupId, postId, author.getId());
            assertThat(post.ratingCount()).isEqualTo(RATERS);
            assertThat(post.avgRating()).isEqualTo(STARS);
        }
        int totalScore = groupMemberRepository.findByGroupIdAndUserId(groupId, author.getId()).orElseThrow().getTotalScore();
        assertThat(totalScore).isEqualTo(postIds.size() * RATERS * STARS);
    }

    private User newUser(String username) {
        authService.register(new RegisterRequest(emailOf(username), username, "password123"));
        return userRepository.findByEmail(emailOf(username)).orElseThrow();
    }

    private Long newPost(Long groupId, User author, long tmdbId) {
        movieRepository.save(new Movie(tmdbId, "Película " + tmdbId, null, null)); // en caché: no se llama a TMDb
        return postService.create(groupId, new CreatePostRequest(tmdbId, null), author).id();
    }
}
