package com.sharebox.sharebox_api.modules.groups;

import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.shared.web.PageResponse;
import jakarta.validation.Valid;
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

@RestController
@RequestMapping("/api/groups")
public class GroupController {

    private final GroupService groupService;
    private final GroupMemberService groupMemberService;

    public GroupController(GroupService groupService, GroupMemberService groupMemberService) {
        this.groupService = groupService;
        this.groupMemberService = groupMemberService;
    }

    @PostMapping
    public GroupDto create(@Valid @RequestBody CreateGroupRequest request, @AuthenticationPrincipal User currentUser) {
        return groupService.create(request, currentUser);
    }

    @GetMapping
    public PageResponse<GroupDto> list(@AuthenticationPrincipal User currentUser,
                                        @PageableDefault(size = 20) Pageable pageable) {
        return groupService.listForMember(currentUser.getId(), pageable);
    }

    @GetMapping("/{id}")
    public GroupDto getById(@PathVariable Long id, @AuthenticationPrincipal User currentUser) {
        return groupService.getById(id, currentUser.getId());
    }

    @PatchMapping("/{id}")
    public GroupDto rename(@PathVariable Long id, @Valid @RequestBody UpdateGroupRequest request,
                            @AuthenticationPrincipal User currentUser) {
        return groupService.rename(id, request, currentUser.getId());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal User currentUser) {
        groupService.delete(id, currentUser.getId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/invite")
    public GroupMemberDto invite(@PathVariable Long id, @Valid @RequestBody InviteMemberRequest request,
                                  @AuthenticationPrincipal User currentUser) {
        return groupMemberService.invite(id, request, currentUser.getId());
    }

    @GetMapping("/{id}/members")
    public PageResponse<GroupMemberDto> members(@PathVariable Long id, @AuthenticationPrincipal User currentUser,
                                                 @PageableDefault(size = 20) Pageable pageable) {
        return groupMemberService.listMembers(id, currentUser.getId(), pageable);
    }

    @PatchMapping("/{id}/members/{userId}")
    public GroupMemberDto updateMemberRole(@PathVariable Long id, @PathVariable Long userId,
                                            @Valid @RequestBody UpdateRoleRequest request,
                                            @AuthenticationPrincipal User currentUser) {
        return groupMemberService.updateRole(id, userId, request, currentUser.getId());
    }

    @DeleteMapping("/{id}/members/{userId}")
    public ResponseEntity<Void> removeMember(@PathVariable Long id, @PathVariable Long userId,
                                              @AuthenticationPrincipal User currentUser) {
        groupMemberService.removeMember(id, userId, currentUser.getId());
        return ResponseEntity.noContent().build();
    }
}
