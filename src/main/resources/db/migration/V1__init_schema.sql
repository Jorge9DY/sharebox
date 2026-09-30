-- Esquema inicial: las 6 tablas del dominio (Sección 4 de PROJECT_SPEC.md).
-- Los índices explícitos "group_members(group_id, user_id)", "posts(group_id)" y
-- "ratings(post_id)" no se crean aparte porque las constraints UNIQUE de más abajo
-- ya generan un índice B-tree que los cubre (regla del prefijo izquierdo).

CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    email         VARCHAR NOT NULL UNIQUE,
    username      VARCHAR NOT NULL UNIQUE,
    password_hash VARCHAR NOT NULL,
    created_at    TIMESTAMP NOT NULL
);

CREATE TABLE groups (
    id         BIGSERIAL PRIMARY KEY,
    name       VARCHAR NOT NULL,
    owner_id   BIGINT NOT NULL REFERENCES users (id),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE group_members (
    id          BIGSERIAL PRIMARY KEY,
    group_id    BIGINT NOT NULL REFERENCES groups (id) ON DELETE CASCADE,
    user_id     BIGINT NOT NULL REFERENCES users (id),
    role        VARCHAR NOT NULL CHECK (role IN ('ADMIN', 'MEMBER')),
    status      VARCHAR NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'REMOVED')),
    total_score INT NOT NULL DEFAULT 0,
    joined_at   TIMESTAMP NOT NULL,
    UNIQUE (group_id, user_id)
);

CREATE TABLE movies (
    id         BIGSERIAL PRIMARY KEY,
    tmdb_id    BIGINT NOT NULL UNIQUE,
    title      VARCHAR NOT NULL,
    poster_url VARCHAR,
    year       INT
);

CREATE TABLE posts (
    id            BIGSERIAL PRIMARY KEY,
    group_id      BIGINT NOT NULL REFERENCES groups (id) ON DELETE CASCADE,
    user_id       BIGINT NOT NULL REFERENCES users (id),
    movie_id      BIGINT NOT NULL REFERENCES movies (id),
    description   VARCHAR(1000),
    avg_rating    DOUBLE PRECISION NOT NULL DEFAULT 0,
    rating_count  INT NOT NULL DEFAULT 0,
    created_at    TIMESTAMP NOT NULL,
    UNIQUE (group_id, user_id, movie_id)
);

CREATE TABLE ratings (
    id            BIGSERIAL PRIMARY KEY,
    post_id       BIGINT NOT NULL REFERENCES posts (id) ON DELETE CASCADE,
    rater_user_id BIGINT NOT NULL REFERENCES users (id),
    stars         SMALLINT NOT NULL CHECK (stars BETWEEN 1 AND 5),
    created_at    TIMESTAMP NOT NULL,
    UNIQUE (post_id, rater_user_id)
);
