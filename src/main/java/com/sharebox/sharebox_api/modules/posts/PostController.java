package com.sharebox.sharebox_api.modules.posts;

import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Posts", description = "Movies shared inside a group. Only active members can see or publish them.")
@RestController
@RequestMapping("/api/groups/{groupId}/posts")
public class PostController {

    private final PostService postService;

    public PostController(PostService postService) {
        this.postService = postService;
    }

    @Operation(summary = "Publish a movie in a group",
            description = "Uses the TMDB id from /api/movies/search. Each member can publish a given movie once per group (409 DUPLICATE_POST).")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @ApiResponse(responseCode = "404", ref = "NotFound")
    @ApiResponse(responseCode = "409", ref = "Conflict")
    @ApiResponse(responseCode = "502", ref = "BadGateway")
    @PostMapping
    public PostDto create(@PathVariable Long groupId, @Valid @RequestBody CreatePostRequest request,
                           @AuthenticationPrincipal User currentUser) {
        return postService.create(groupId, request, currentUser);
    }

    @Operation(summary = "List a group's posts",
            description = "Newest first. Includes avgRating, ratingCount and myRating (the caller's own rating, or null).")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @GetMapping
    public PageResponse<PostDto> list(@PathVariable Long groupId, @AuthenticationPrincipal User currentUser,
                                       @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return postService.listForGroup(groupId, currentUser.getId(), pageable);
    }

    @Operation(summary = "Get a post")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @ApiResponse(responseCode = "404", ref = "NotFound")
    @GetMapping("/{id}")
    public PostDto getById(@PathVariable Long groupId, @PathVariable Long id,
                            @AuthenticationPrincipal User currentUser) {
        return postService.getById(groupId, id, currentUser.getId());
    }

    @Operation(summary = "Delete a post", description = "Only its author or a group admin.")
    @ApiResponse(responseCode = "204", description = "Post deleted (with its ratings).")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @ApiResponse(responseCode = "404", ref = "NotFound")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long groupId, @PathVariable Long id,
                                        @AuthenticationPrincipal User currentUser) {
        postService.delete(groupId, id, currentUser.getId());
        return ResponseEntity.noContent().build();
    }
}
