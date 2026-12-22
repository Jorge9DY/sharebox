package com.sharebox.sharebox_api.modules.posts;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PostRepository extends JpaRepository<Post, Long> {

    boolean existsByGroupIdAndAuthorIdAndMovieId(Long groupId, Long authorId, Long movieId);

    /** SELECT ... FOR UPDATE: quien vaya a modificar o borrar el mismo post espera a que termine esta transacción. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Post p WHERE p.id = :id")
    Optional<Post> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            SELECT new com.sharebox.sharebox_api.modules.posts.PostRow(
                p.id, p.movie.id, p.movie.tmdbId, p.movie.title, p.movie.posterUrl, p.movie.year,
                p.author.id, p.author.username, p.description, p.avgRating, p.ratingCount, r.stars, p.createdAt)
            FROM Post p
            LEFT JOIN Rating r ON r.post = p AND r.raterUser.id = :currentUserId
            WHERE p.group.id = :groupId
            ORDER BY p.createdAt DESC
            """)
    Page<PostRow> findPostRowsForGroup(@Param("groupId") Long groupId, @Param("currentUserId") Long currentUserId, Pageable pageable);

    @Query("""
            SELECT new com.sharebox.sharebox_api.modules.posts.PostRow(
                p.id, p.movie.id, p.movie.tmdbId, p.movie.title, p.movie.posterUrl, p.movie.year,
                p.author.id, p.author.username, p.description, p.avgRating, p.ratingCount, r.stars, p.createdAt)
            FROM Post p
            LEFT JOIN Rating r ON r.post = p AND r.raterUser.id = :currentUserId
            WHERE p.id = :postId AND p.group.id = :groupId
            """)
    Optional<PostRow> findPostRow(@Param("postId") Long postId, @Param("groupId") Long groupId, @Param("currentUserId") Long currentUserId);
}
