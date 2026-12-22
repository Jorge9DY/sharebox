package com.sharebox.sharebox_api.modules.groups;

import com.sharebox.sharebox_api.modules.users.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;

/**
 * Con @DynamicUpdate, cada UPDATE escribe solo las columnas que han cambiado. Sin él, un cambio de rol volvería
 * a escribir también el total_score que leyó y desharía un voto recibido entretanto.
 */
@Entity
@DynamicUpdate
@Table(name = "group_members")
public class GroupMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private GroupRole role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MemberStatus status;

    @Column(name = "total_score", nullable = false)
    private Integer totalScore;

    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;

    protected GroupMember() {
    }

    public GroupMember(Group group, User user, GroupRole role) {
        this.group = group;
        this.user = user;
        this.role = role;
        this.status = MemberStatus.ACTIVE;
        this.totalScore = 0;
        this.joinedAt = Instant.now();
    }

    public void addToScore(int delta) {
        this.totalScore += delta;
    }

    public void changeRole(GroupRole newRole) {
        this.role = newRole;
    }

    public void markRemoved() {
        this.status = MemberStatus.REMOVED;
    }

    public void reactivate() {
        this.status = MemberStatus.ACTIVE;
        this.role = GroupRole.MEMBER;
        this.joinedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Group getGroup() {
        return group;
    }

    public User getUser() {
        return user;
    }

    public GroupRole getRole() {
        return role;
    }

    public MemberStatus getStatus() {
        return status;
    }

    public Integer getTotalScore() {
        return totalScore;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }
}
