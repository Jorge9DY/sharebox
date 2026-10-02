package com.sharebox.sharebox_api.modules.ratings;

import com.sharebox.sharebox_api.modules.posts.PostDto;
import com.sharebox.sharebox_api.modules.posts.PostService;
import com.sharebox.sharebox_api.modules.users.User;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/posts/{postId}/ratings")
public class RatingController {

    private final RatingService ratingService;
    private final PostService postService;

    public RatingController(RatingService ratingService, PostService postService) {
        this.ratingService = ratingService;
        this.postService = postService;
    }

    @PostMapping
    public PostDto rate(@PathVariable Long postId, @Valid @RequestBody RateRequest request,
                         @AuthenticationPrincipal User currentUser) {
        Long groupId = ratingService.rate(postId, request, currentUser);
        return postService.getById(groupId, postId, currentUser.getId());
    }

    @DeleteMapping
    public ResponseEntity<Void> deleteRating(@PathVariable Long postId, @AuthenticationPrincipal User currentUser) {
        ratingService.deleteRating(postId, currentUser);
        return ResponseEntity.noContent().build();
    }
}
