-- Robot di ricerca: uno per ogni posizione cercata dall'utente
CREATE TABLE search_robots (
    id                 BIGSERIAL    PRIMARY KEY,
    user_id            BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name               VARCHAR(100) NOT NULL,
    keywords           VARCHAR(255) NOT NULL,
    excluded_keywords  VARCHAR(255),
    country_code       VARCHAR(2)      REFERENCES countries(code),
    region_id          INT          REFERENCES regions(id),
    province_id        INT          REFERENCES provinces(id),
    remote_option      VARCHAR(20)  NOT NULL DEFAULT 'ANY',
    contract_type      VARCHAR(30),
    experience_level   VARCHAR(30),
    min_salary         INT,
    frequency          VARCHAR(30)  NOT NULL DEFAULT 'DAILY',
    active             BOOLEAN      NOT NULL DEFAULT TRUE,
    last_run_at        TIMESTAMP,
    created_at         TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMP    NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_search_robots_user ON search_robots(user_id);

-- Fonti selezionate per ogni robot
CREATE TABLE robot_sources (
    robot_id     BIGINT      NOT NULL REFERENCES search_robots(id) ON DELETE CASCADE,
    source_code  VARCHAR(30) NOT NULL REFERENCES job_sources(code),
    PRIMARY KEY (robot_id, source_code)
);

-- Siti da monitorare (scraping) per ogni robot
CREATE TABLE robot_sites (
    id               BIGSERIAL     PRIMARY KEY,
    robot_id         BIGINT        NOT NULL REFERENCES search_robots(id) ON DELETE CASCADE,
    url              VARCHAR(1000) NOT NULL,
    label            VARCHAR(100),
    enabled          BOOLEAN       NOT NULL DEFAULT TRUE,
    last_status      VARCHAR(20),               -- null = mai letto, OK, ERROR
    last_checked_at  TIMESTAMP,
    last_error       VARCHAR(500),
    created_at       TIMESTAMP     NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_robot_sites_robot ON robot_sites(robot_id);
