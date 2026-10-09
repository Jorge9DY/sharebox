package com.sharebox.sharebox_api.modules.groups;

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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Groups", description = "Groups and their members. Roles (ADMIN/MEMBER) are per group, not global.")
@RestController
@RequestMapping("/api/groups")
public class GroupController {

    private final GroupService groupService;
    private final GroupMemberService groupMemberService;

    public GroupController(GroupService groupService, GroupMemberService groupMemberService) {
        this.groupService = groupService;
        this.groupMemberService = groupMemberService;
    }

    @Operation(summary = "Create a group", description = "The creator becomes its first ADMIN.")
    @PostMapping
    public GroupDto create(@Valid @RequestBody CreateGroupRequest request, @AuthenticationPrincipal User currentUser) {
        return groupService.create(request, currentUser);
    }

    @Operation(summary = "List my groups", description = "Groups where the authenticated user is an active member, newest first.")
    @GetMapping
    public PageResponse<GroupDto> list(@AuthenticationPrincipal User currentUser,
                                        @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return groupService.listForMember(currentUser.getId(), pageable);
    }

    @Operation(summary = "Get a group")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @GetMapping("/{id}")
    public GroupDto getById(@PathVariable Long id, @AuthenticationPrincipal User currentUser) {
        return groupService.getById(id, currentUser.getId());
    }

    @Operation(summary = "Rename a group", description = "Admins only.")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @PatchMapping("/{id}")
    public GroupDto rename(@PathVariable Long id, @Valid @RequestBody UpdateGroupRequest request,
                            @AuthenticationPrincipal User currentUser) {
        return groupService.rename(id, request, currentUser.getId());
    }

    @Operation(summary = "Delete a group", description = "Admins only. Deletes its posts and ratings too.")
    @ApiResponse(responseCode = "204", description = "Group deleted.")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal User currentUser) {
        groupService.delete(id, currentUser.getId());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Invite a user by email", description = "Admins only. Re-inviting an expelled member reactivates them as MEMBER.")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @ApiResponse(responseCode = "404", ref = "NotFound")
    @ApiResponse(responseCode = "409", ref = "Conflict")
    @PostMapping("/{id}/invite")
    public GroupMemberDto invite(@PathVariable Long id, @Valid @RequestBody InviteMemberRequest request,
                                  @AuthenticationPrincipal User currentUser) {
        return groupMemberService.invite(id, request, currentUser.getId());
    }

    @Operation(summary = "List active members")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @GetMapping("/{id}/members")
    public PageResponse<GroupMemberDto> members(@PathVariable Long id, @AuthenticationPrincipal User currentUser,
                                                 @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return groupMemberService.listMembers(id, currentUser.getId(), pageable);
    }

    @Operation(summary = "Change a member's role",
            description = "Admins only. Demoting the last active admin is rejected with 409 LAST_ADMIN.")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @ApiResponse(responseCode = "404", ref = "NotFound")
    @ApiResponse(responseCode = "409", ref = "Conflict")
    @PatchMapping("/{id}/members/{userId}")
    public GroupMemberDto updateMemberRole(@PathVariable Long id, @PathVariable Long userId,
                                            @Valid @RequestBody UpdateRoleRequest request,
                                            @AuthenticationPrincipal User currentUser) {
        return groupMemberService.updateRole(id, userId, request, currentUser.getId());
    }

    @Operation(summary = "Expel a member",
            description = "Admins only. Soft delete: the member's posts, ratings and score are kept. "
                    + "Expelling the last active admin is rejected with 409 LAST_ADMIN.")
    @ApiResponse(responseCode = "204", description = "Member expelled.")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @ApiResponse(responseCode = "404", ref = "NotFound")
    @ApiResponse(responseCode = "409", ref = "Conflict")
    @DeleteMapping("/{id}/members/{userId}")
    public ResponseEntity<Void> removeMember(@PathVariable Long id, @PathVariable Long userId,
                                              @AuthenticationPrincipal User currentUser) {
        groupMemberService.removeMember(id, userId, currentUser.getId());
        return ResponseEntity.noContent().build();
    }
}
