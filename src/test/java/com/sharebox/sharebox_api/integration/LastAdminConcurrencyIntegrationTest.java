package com.sharebox.sharebox_api.integration;

import com.sharebox.sharebox_api.modules.auth.AuthService;
import com.sharebox.sharebox_api.modules.auth.RegisterRequest;
import com.sharebox.sharebox_api.modules.groups.CreateGroupRequest;
import com.sharebox.sharebox_api.modules.groups.GroupMemberRepository;
import com.sharebox.sharebox_api.modules.groups.GroupMemberService;
import com.sharebox.sharebox_api.modules.groups.GroupRole;
import com.sharebox.sharebox_api.modules.groups.GroupService;
import com.sharebox.sharebox_api.modules.groups.InviteMemberRequest;
import com.sharebox.sharebox_api.modules.groups.MemberStatus;
import com.sharebox.sharebox_api.modules.groups.UpdateRoleRequest;
import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.modules.users.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La prueba de carrera de la Fase 7 (40 pares de peticiones con curl), convertida en un test repetible:
 * dos admins se degradan mutuamente a la vez, en muchos grupos, contra Postgres real. Sin el bloqueo
 * pesimista de GroupMemberService algunos grupos acaban sin admins; con él, nunca.
 * <p>
 * Llama a los servicios directamente (no por HTTP): cada llamada desde otro hilo pasa por el proxy de
 * Spring y abre su propia transacción, que es lo que reproduce la concurrencia real.
 */
class LastAdminConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final int ITERATIONS = 40;

    @Autowired private AuthService authService;
    @Autowired private UserRepository userRepository;
    @Autowired private GroupService groupService;
    @Autowired private GroupMemberService groupMemberService;
    @Autowired private GroupMemberRepository groupMemberRepository;

    @Test
    void dosAdminsQueSeDegradanALaVez_nuncaDejanElGrupoSinAdmins() throws Exception {
        User adminA = newUser(unique("adminA"));
        User adminB = newUser(unique("adminB"));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        int groupsWithoutAdmins = 0;

        try {
            for (int i = 0; i < ITERATIONS; i++) {
                Long groupId = groupWithTwoAdmins(adminA, adminB, i);

                CountDownLatch start = new CountDownLatch(1);
                Future<?> aDemotesB = pool.submit(() -> demote(start, groupId, adminB, adminA));
                Future<?> bDemotesA = pool.submit(() -> demote(start, groupId, adminA, adminB));
                start.countDown(); // las dos degradaciones arrancan a la vez
                aDemotesB.get();
                bDemotesA.get();

                long admins = groupMemberRepository.countByGroupIdAndRoleAndStatus(groupId, GroupRole.ADMIN, MemberStatus.ACTIVE);
                if (admins == 0) {
                    groupsWithoutAdmins++;
                }
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(groupsWithoutAdmins)
                .as("grupos que quedaron sin ningún admin, de %d", ITERATIONS)
                .isZero();
    }

    private User newUser(String username) {
        authService.register(new RegisterRequest(emailOf(username), username, "password123"));
        return userRepository.findByEmail(emailOf(username)).orElseThrow();
    }

    private Long groupWithTwoAdmins(User adminA, User adminB, int i) {
        Long groupId = groupService.create(new CreateGroupRequest("carrera-" + i), adminA).id();
        groupMemberService.invite(groupId, new InviteMemberRequest(adminB.getEmail()), adminA.getId());
        groupMemberService.updateRole(groupId, adminB.getId(), new UpdateRoleRequest(GroupRole.ADMIN), adminA.getId());
        return groupId;
    }

    /** El que pierde la carrera recibe una excepción de negocio (403 o 409 en la API): es lo esperado. */
    private Void demote(CountDownLatch start, Long groupId, User target, User actor) throws InterruptedException {
        start.await();
        try {
            groupMemberService.updateRole(groupId, target.getId(), new UpdateRoleRequest(GroupRole.MEMBER), actor.getId());
        } catch (RuntimeException expectedForTheLoser) {
            // InsufficientRoleException (ya lo han degradado) o LastAdminException
        }
        return null;
    }
}
