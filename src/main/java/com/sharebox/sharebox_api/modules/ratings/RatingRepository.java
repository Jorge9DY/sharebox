package com.sharebox.sharebox_api.modules.ratings;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface RatingRepository extends JpaRepository<Rating, Long> {

    Optional<Rating> findByPostIdAndRaterUserId(Long postId, Long raterUserId);

    /** Total de estrellas recibidas por un post (0 si no tiene ratings). */
    @Query("SELECT COALESCE(SUM(r.stars), 0) FROM Rating r WHERE r.post.id = :postId")
    long sumStarsByPostId(@Param("postId") Long postId);
}
