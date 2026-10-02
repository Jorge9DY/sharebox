package com.sharebox.sharebox_api.modules.ratings;

import com.sharebox.sharebox_api.modules.posts.Post;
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
@Table(name = "ratings")
public class Rating {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "post_id", nullable = false)
    private Post post;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rater_user_id", nullable = false)
    private User raterUser;

    @Column(nullable = false)
    private Short stars;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Rating() {
    }

    public Rating(Post post, User raterUser, short stars) {
        this.post = post;
        this.raterUser = raterUser;
        this.stars = stars;
        this.createdAt = Instant.now();
    }

    public void changeStars(short newStars) {
        this.stars = newStars;
    }

    public Long getId() {
        return id;
    }

    public Post getPost() {
        return post;
    }

    public User getRaterUser() {
        return raterUser;
    }

    public Short getStars() {
        return stars;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
