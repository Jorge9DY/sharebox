package com.sharebox.sharebox_api.modules.posts;

import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.shared.web.PageResponse;
import jakarta.validation.Valid;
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

@RestController
@RequestMapping("/api/groups/{groupId}/posts")
public class PostController {

    private final PostService postService;

    public PostController(PostService postService) {
        this.postService = postService;
    }

    @PostMapping
    public PostDto create(@PathVariable Long groupId, @Valid @RequestBody CreatePostRequest request,
                           @AuthenticationPrincipal User currentUser) {
        return postService.create(groupId, request, currentUser);
    }

    @GetMapping
    public PageResponse<PostDto> list(@PathVariable Long groupId, @AuthenticationPrincipal User currentUser,
                                       @PageableDefault(size = 20) Pageable pageable) {
        return postService.listForGroup(groupId, currentUser.getId(), pageable);
    }

    @GetMapping("/{id}")
    public PostDto getById(@PathVariable Long groupId, @PathVariable Long id,
                            @AuthenticationPrincipal User currentUser) {
        return postService.getById(groupId, id, currentUser.getId());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long groupId, @PathVariable Long id,
                                        @AuthenticationPrincipal User currentUser) {
        postService.delete(groupId, id, currentUser.getId());
        return ResponseEntity.noContent().build();
    }
}
