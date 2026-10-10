package com.sharebox.sharebox_api.demo;

import com.sharebox.sharebox_api.modules.auth.AuthService;
import com.sharebox.sharebox_api.modules.auth.RegisterRequest;
import com.sharebox.sharebox_api.modules.groups.AlreadyGroupMemberException;
import com.sharebox.sharebox_api.modules.groups.CreateGroupRequest;
import com.sharebox.sharebox_api.modules.groups.GroupDto;
import com.sharebox.sharebox_api.modules.groups.GroupMemberService;
import com.sharebox.sharebox_api.modules.groups.GroupService;
import com.sharebox.sharebox_api.modules.groups.InviteMemberRequest;
import com.sharebox.sharebox_api.modules.posts.CreatePostRequest;
import com.sharebox.sharebox_api.modules.posts.PostService;
import com.sharebox.sharebox_api.modules.ratings.RateRequest;
import com.sharebox.sharebox_api.modules.ratings.RatingService;
import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.modules.users.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Datos de ejemplo para la demo pública (solo con el perfil "demo"; nunca como migración Flyway, para no
 * mezclarlos con el esquema real). Todo se crea a través de los servicios reales, así que medias, contadores
 * y ranking salen de la misma lógica que en producción.
 * <p>
 * El usuario demo tiene credenciales PÚBLICAS (van en el README), así que es un MEMBER normal: puede publicar
 * y puntuar, pero no borrar el grupo ni expulsar a nadie. El grupo es de "carla" (ADMIN), y carla, ana y beto
 * tienen contraseñas aleatorias que no se publican.
 */
@Component
@Profile("demo")
public class DemoDataSeeder implements ApplicationRunner {

    public static final String DEMO_EMAIL = "demo@sharebox.app";
    public static final String DEMO_PASSWORD = "sharebox-demo";
    public static final String GROUP_NAME = "Cinéfilos Sharebox (demo)";

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private record DemoPost(long tmdbId, String author, String description, Map<String, Integer> ratings) {
    }

    private static final List<DemoPost> POSTS = List.of(
            new DemoPost(603, "ana", "Sigue pareciendo del futuro. Imprescindible.",
                    Map.of("beto", 5, "carla", 4, "demo", 5)),
            new DemoPost(129, "beto", "La mejor película de animación que he visto.",
                    Map.of("ana", 5, "carla", 5, "demo", 4)),
            new DemoPost(194, "carla", "Para un domingo por la tarde.",
                    Map.of("ana", 4, "beto", 3)),
            new DemoPost(27205, "demo", "Hay que verla dos veces para entenderla.",
                    Map.of("ana", 4, "beto", 5, "carla", 3)),
            new DemoPost(680, "ana", "Diálogos que no envejecen.",
                    Map.of("beto", 4, "carla", 3)));

    private final AuthService authService;
    private final UserRepository userRepository;
    private final GroupService groupService;
    private final GroupMemberService groupMemberService;
    private final PostService postService;
    private final RatingService ratingService;

    public DemoDataSeeder(AuthService authService, UserRepository userRepository, GroupService groupService,
                          GroupMemberService groupMemberService, PostService postService, RatingService ratingService) {
        this.authService = authService;
        this.userRepository = userRepository;
        this.groupService = groupService;
        this.groupMemberService = groupMemberService;
        this.postService = postService;
        this.ratingService = ratingService;
    }

    @Override
    public void run(ApplicationArguments args) {
        // Un ApplicationRunner que lanza una excepción detiene el arranque de Spring: la demo es secundaria,
        // la API tiene que arrancar igualmente.
        try {
            seed();
        } catch (RuntimeException ex) {
            log.error("No se pudieron crear los datos de demo; la API arranca igualmente.", ex);
        }
    }

    /**
     * Idempotente PASO A PASO: cada usuario, el grupo, cada invitación y cada post se crean solo si faltan.
     * Así un arranque posterior completa lo que quedó a medias (p. ej. si TMDb falló la primera vez), y
     * repone los posts de demo que un visitante haya borrado.
     */
    public void seed() {
        Map<String, User> users = new HashMap<>();
        users.put("carla", findOrRegister("carla.demo@sharebox.app", "carla", randomPassword()));
        users.put("ana", findOrRegister("ana.demo@sharebox.app", "ana", randomPassword()));
        users.put("beto", findOrRegister("beto.demo@sharebox.app", "beto", randomPassword()));
        users.put("demo", findOrRegister(DEMO_EMAIL, "demo", DEMO_PASSWORD));

        User owner = users.get("carla");
        Long groupId = findOrCreateGroup(owner);
        for (String name : List.of("ana", "beto", "demo")) {
            try {
                groupMemberService.invite(groupId, new InviteMemberRequest(users.get(name).getEmail()), owner.getId());
            } catch (AlreadyGroupMemberException alreadyMember) {
                // arranques posteriores: ya estaba
            }
        }

        Set<String> existingPosts = postService.listForGroup(groupId, owner.getId(), PageRequest.of(0, 100)).content().stream()
                .map(post -> postKey(post.movie().tmdbId(), post.author().username()))
                .collect(Collectors.toSet());

        int created = 0;
        int failed = 0;
        for (DemoPost demoPost : POSTS) {
            if (existingPosts.contains(postKey(demoPost.tmdbId(), demoPost.author()))) {
                continue;
            }
            Long postId;
            try {
                postId = postService.create(groupId,
                        new CreatePostRequest(demoPost.tmdbId(), demoPost.description()), users.get(demoPost.author())).id();
            } catch (RuntimeException ex) {
                // TMDb caído, sin API key o película inexistente: la demo sigue siendo útil sin ese post,
                // y el próximo arranque lo volverá a intentar.
                log.warn("Demo: no se pudo publicar la película TMDb {} ({}). Se reintentará en el próximo arranque.",
                        demoPost.tmdbId(), ex.getMessage());
                failed++;
                continue;
            }
            demoPost.ratings().forEach((rater, stars) ->
                    ratingService.rate(postId, new RateRequest(stars), users.get(rater)));
            created++;
        }
        log.info("Datos de demo: {} posts creados ahora, {} ya existían, {} fallidos. Usuario demo: {}",
                created, POSTS.size() - created - failed, failed, DEMO_EMAIL);
    }

    private User findOrRegister(String email, String username, String password) {
        return userRepository.findByEmail(email).orElseGet(() -> {
            authService.register(new RegisterRequest(email, username, password));
            return userRepository.findByEmail(email).orElseThrow();
        });
    }

    private Long findOrCreateGroup(User owner) {
        return groupService.listForMember(owner.getId(), PageRequest.of(0, 50)).content().stream()
                .filter(group -> GROUP_NAME.equals(group.name()))
                .map(GroupDto::id)
                .findFirst()
                .orElseGet(() -> groupService.create(new CreateGroupRequest(GROUP_NAME), owner).id());
    }

    private static String postKey(Long tmdbId, String authorUsername) {
        return tmdbId + ":" + authorUsername;
    }

    private String randomPassword() {
        return UUID.randomUUID().toString(); // nadie necesita entrar con estas cuentas
    }
}
