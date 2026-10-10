package com.sharebox.sharebox_api.demo;

import com.sharebox.sharebox_api.modules.auth.AuthService;
import com.sharebox.sharebox_api.modules.auth.RegisterRequest;
import com.sharebox.sharebox_api.modules.groups.CreateGroupRequest;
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
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
        seed();
    }

    /** Idempotente: si el usuario demo ya existe (arranques posteriores), no hace nada. */
    public void seed() {
        if (userRepository.existsByEmail(DEMO_EMAIL)) {
            log.info("Datos de demo ya presentes: no se vuelven a crear.");
            return;
        }

        Map<String, User> users = new HashMap<>();
        users.put("carla", register("carla", randomPassword()));
        users.put("ana", register("ana", randomPassword()));
        users.put("beto", register("beto", randomPassword()));
        users.put("demo", registerDemo());

        User owner = users.get("carla");
        Long groupId = groupService.create(new CreateGroupRequest(GROUP_NAME), owner).id();
        for (String name : List.of("ana", "beto", "demo")) {
            groupMemberService.invite(groupId, new InviteMemberRequest(users.get(name).getEmail()), owner.getId());
        }

        int created = 0;
        for (DemoPost demoPost : POSTS) {
            Long postId;
            try {
                postId = postService.create(groupId,
                        new CreatePostRequest(demoPost.tmdbId(), demoPost.description()), users.get(demoPost.author())).id();
            } catch (RuntimeException ex) {
                // TMDb caído, sin API key o película inexistente: la demo sigue siendo útil sin ese post.
                log.warn("Demo: no se pudo publicar la película TMDb {} ({}). Se omite.", demoPost.tmdbId(), ex.getMessage());
                continue;
            }
            demoPost.ratings().forEach((rater, stars) ->
                    ratingService.rate(postId, new RateRequest(stars), users.get(rater)));
            created++;
        }
        log.info("Datos de demo creados: 4 usuarios, 1 grupo, {} de {} posts. Usuario demo: {}",
                created, POSTS.size(), DEMO_EMAIL);
    }

    private User registerDemo() {
        authService.register(new RegisterRequest(DEMO_EMAIL, "demo", DEMO_PASSWORD));
        return userRepository.findByEmail(DEMO_EMAIL).orElseThrow();
    }

    private User register(String username, String password) {
        String email = username + ".demo@sharebox.app";
        authService.register(new RegisterRequest(email, username, password));
        return userRepository.findByEmail(email).orElseThrow();
    }

    private String randomPassword() {
        return UUID.randomUUID().toString(); // nadie necesita entrar con estas cuentas
    }
}
