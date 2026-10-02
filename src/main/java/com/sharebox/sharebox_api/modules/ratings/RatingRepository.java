package com.sharebox.sharebox_api.modules.ratings;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface RatingRepository extends JpaRepository<Rating, Long> {

    Optional<Rating> findByPostIdAndRaterUserId(Long postId, Long raterUserId);
}
