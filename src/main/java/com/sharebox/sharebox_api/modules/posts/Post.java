package com.sharebox.sharebox_api.modules.posts;

import com.sharebox.sharebox_api.modules.groups.Group;
import com.sharebox.sharebox_api.modules.movies.Movie;
import com.sharebox.sharebox_api.modules.users.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "posts")
public class Post {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User author;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "movie_id", nullable = false)
    private Movie movie;

    @Column(length = 1000)
    private String description;

    @Column(name = "avg_rating", nullable = false)
    private Double avgRating;

    @Column(name = "rating_count", nullable = false)
    private Integer ratingCount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Post() {
    }

    public Post(Group group, User author, Movie movie, String description) {
        this.group = group;
        this.author = author;
        this.movie = movie;
        this.description = description;
        this.avgRating = 0.0;
        this.ratingCount = 0;
        this.createdAt = Instant.now();
    }

    public void applyAggregates(double avgRating, int ratingCount) {
        this.avgRating = avgRating;
        this.ratingCount = ratingCount;
    }

    public Long getId() {
        return id;
    }

    public Group getGroup() {
        return group;
    }

    public User getAuthor() {
        return author;
    }

    public Movie getMovie() {
        return movie;
    }

    public String getDescription() {
        return description;
    }

    public Double getAvgRating() {
        return avgRating;
    }

    public Integer getRatingCount() {
        return ratingCount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
