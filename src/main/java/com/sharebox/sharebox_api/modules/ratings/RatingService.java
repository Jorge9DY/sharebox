package com.sharebox.sharebox_api.modules.ratings;

import com.sharebox.sharebox_api.modules.groups.GroupMember;
import com.sharebox.sharebox_api.modules.groups.GroupMemberService;
import com.sharebox.sharebox_api.modules.posts.Post;
import com.sharebox.sharebox_api.modules.posts.PostDeletingEvent;
import com.sharebox.sharebox_api.modules.posts.PostService;
import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.shared.security.GroupAuthorizationService;
import com.sharebox.sharebox_api.shared.web.ResourceNotFoundException;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class RatingService {

    private final RatingRepository ratingRepository;
    private final PostService postService;
    private final GroupMemberService groupMemberService;
    private final GroupAuthorizationService groupAuthorizationService;

    public RatingService(RatingRepository ratingRepository, PostService postService,
                          GroupMemberService groupMemberService, GroupAuthorizationService groupAuthorizationService) {
        this.ratingRepository = ratingRepository;
        this.postService = postService;
        this.groupMemberService = groupMemberService;
        this.groupAuthorizationService = groupAuthorizationService;
    }

    /**
     * Upsert de la puntuación del usuario autenticado sobre un post. Devuelve el groupId del post
     * para que el controller pueda pedirle a PostService el PostDto actualizado.
     * <p>
     * Los bloqueos se toman siempre en el mismo orden (primero el post, después la membresía del autor), también
     * al quitar un voto y al borrar un post, para que dos operaciones no se esperen mutuamente (deadlock).
     */
    @Transactional
    public Long rate(Long postId, RateRequest request, User rater) {
        Post post = postService.getPostForUpdateOrThrow(postId);
        Long groupId = post.getGroup().getId();

        groupAuthorizationService.requireActiveMember(groupId, rater.getId());

        if (post.getAuthor().getId().equals(rater.getId())) {
            throw new SelfRatingNotAllowedException("No puedes puntuar tu propia publicación.");
        }

        GroupMember authorMembership = groupMemberService.getMembershipForUpdateOrThrow(groupId, post.getAuthor().getId());

        short stars = request.stars().shortValue();
        Optional<Rating> existingRating = ratingRepository.findByPostIdAndRaterUserId(postId, rater.getId());

        if (existingRating.isPresent()) {
            updateExistingRating(post, authorMembership, existingRating.get(), stars);
        } else {
            insertNewRating(post, authorMembership, rater, stars);
        }

        return groupId;
    }

    @Transactional
    public void deleteRating(Long postId, User rater) {
        Post post = postService.getPostForUpdateOrThrow(postId);
        Long groupId = post.getGroup().getId();

        groupAuthorizationService.requireActiveMember(groupId, rater.getId());

        Rating rating = ratingRepository.findByPostIdAndRaterUserId(postId, rater.getId())
                .orElseThrow(() -> new ResourceNotFoundException("No has puntuado esta publicación."));

        GroupMember authorMembership = groupMemberService.getMembershipForUpdateOrThrow(groupId, post.getAuthor().getId());

        int oldCount = post.getRatingCount();
        int newCount = oldCount - 1;
        double newAvg = newCount == 0 ? 0.0 : ((post.getAvgRating() * oldCount) - rating.getStars()) / newCount;
        post.applyAggregates(newAvg, newCount);

        authorMembership.addToScore(-rating.getStars());

        ratingRepository.delete(rating);
    }

    /**
     * Mantiene la invariante total_score = suma de estrellas recibidas cuando se borra un post: sus ratings
     * van a desaparecer por ON DELETE CASCADE, así que el autor pierde esas estrellas. Se ejecuta de forma
     * síncrona dentro de la transacción de PostService.delete: si el borrado falla, esto también se deshace.
     */
    @EventListener
    @Transactional
    public void onPostDeleting(PostDeletingEvent event) {
        long stars = ratingRepository.sumStarsByPostId(event.postId());
        if (stars == 0) {
            return;
        }
        GroupMember authorMembership = groupMemberService.getMembershipForUpdateOrThrow(event.groupId(), event.authorId());
        authorMembership.addToScore((int) -stars);
    }

    private void insertNewRating(Post post, GroupMember authorMembership, User rater, short stars) {
        ratingRepository.save(new Rating(post, rater, stars));

        int newCount = post.getRatingCount() + 1;
        double newAvg = ((post.getAvgRating() * post.getRatingCount()) + stars) / newCount;
        post.applyAggregates(newAvg, newCount);

        authorMembership.addToScore(stars);
    }

    private void updateExistingRating(Post post, GroupMember authorMembership, Rating rating, short newStars) {
        short oldStars = rating.getStars();
        rating.changeStars(newStars);

        int ratingCount = post.getRatingCount();
        double newAvg = ((post.getAvgRating() * ratingCount) - oldStars + newStars) / ratingCount;
        post.applyAggregates(newAvg, ratingCount);

        authorMembership.addToScore(newStars - oldStars);
    }
}
