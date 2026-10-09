package com.sharebox.sharebox_api.modules.ratings;

import com.sharebox.sharebox_api.modules.posts.PostDto;
import com.sharebox.sharebox_api.modules.posts.PostService;
import com.sharebox.sharebox_api.modules.users.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Ratings", description = "1-5 star ratings on posts. Averages and the ranking are updated incrementally.")
@RestController
@RequestMapping("/api/posts/{postId}/ratings")
public class RatingController {

    private final RatingService ratingService;
    private final PostService postService;

    public RatingController(RatingService ratingService, PostService postService) {
        this.ratingService = ratingService;
        this.postService = postService;
    }

    @Operation(summary = "Rate a post (or change my rating)",
            description = "Upsert: rating again replaces the previous value. You cannot rate your own post "
                    + "(403 SELF_RATING_NOT_ALLOWED). Returns the updated post.")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @ApiResponse(responseCode = "404", ref = "NotFound")
    @PostMapping
    public PostDto rate(@PathVariable Long postId, @Valid @RequestBody RateRequest request,
                         @AuthenticationPrincipal User currentUser) {
        Long groupId = ratingService.rate(postId, request, currentUser);
        return postService.getById(groupId, postId, currentUser.getId());
    }

    @Operation(summary = "Remove my rating")
    @ApiResponse(responseCode = "204", description = "Rating removed.")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @ApiResponse(responseCode = "404", ref = "NotFound")
    @DeleteMapping
    public ResponseEntity<Void> deleteRating(@PathVariable Long postId, @AuthenticationPrincipal User currentUser) {
        ratingService.deleteRating(postId, currentUser);
        return ResponseEntity.noContent().build();
    }
}
