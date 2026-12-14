-- Annunci raccolti dalle fonti (unici per fonte + id esterno)
CREATE TABLE job_ads (
    id                   BIGSERIAL     PRIMARY KEY,
    source_code          VARCHAR(30)   NOT NULL REFERENCES job_sources(code),
    external_id          VARCHAR(255)  NOT NULL,
    url                  VARCHAR(1000) NOT NULL,
    title                VARCHAR(500)  NOT NULL,
    company              VARCHAR(255),
    location             VARCHAR(255),
    description_excerpt  TEXT,
    remote               BOOLEAN       NOT NULL DEFAULT FALSE,
    salary_text          VARCHAR(255),
    contract_text        VARCHAR(255),
    published_at         TIMESTAMP,
    first_seen_at        TIMESTAMP     NOT NULL DEFAULT NOW(),
    last_seen_at         TIMESTAMP     NOT NULL DEFAULT NOW(),
    UNIQUE (source_code, external_id)
);
CREATE INDEX idx_job_ads_published ON job_ads(published_at DESC);

-- Esecuzioni dei robot
CREATE TABLE robot_runs (
    id             BIGSERIAL    PRIMARY KEY,
    robot_id       BIGINT       NOT NULL REFERENCES search_robots(id) ON DELETE CASCADE,
    trigger_type   VARCHAR(20)  NOT NULL,             -- MANUAL, SCHEDULED
    status         VARCHAR(20)  NOT NULL,             -- RUNNING, SUCCESS, PARTIAL, FAILED
    started_at     TIMESTAMP    NOT NULL DEFAULT NOW(),
    finished_at    TIMESTAMP,
    ads_found      INT          NOT NULL DEFAULT 0,   -- annunci che rispettano i criteri
    ads_new        INT          NOT NULL DEFAULT 0,   -- annunci mai trovati prima da questo robot
    message        VARCHAR(1000)
);
CREATE INDEX idx_robot_runs_robot ON robot_runs(robot_id, started_at DESC);
-- al massimo una esecuzione in corso per robot
CREATE UNIQUE INDEX uq_robot_runs_running ON robot_runs(robot_id) WHERE status = 'RUNNING';

-- Dettaglio per fonte di ogni esecuzione
CREATE TABLE robot_run_sources (
    id           BIGSERIAL    PRIMARY KEY,
    run_id       BIGINT       NOT NULL REFERENCES robot_runs(id) ON DELETE CASCADE,
    source_code  VARCHAR(30)  NOT NULL,
    status       VARCHAR(20)  NOT NULL,               -- SUCCESS, FAILED, SKIPPED
    fetched      INT          NOT NULL DEFAULT 0,     -- annunci letti dalla fonte
    matched      INT          NOT NULL DEFAULT 0,     -- annunci che rispettano i criteri
    new_ads      INT          NOT NULL DEFAULT 0,
    duration_ms  BIGINT       NOT NULL DEFAULT 0,
    message      VARCHAR(1000)
);
CREATE INDEX idx_robot_run_sources_run ON robot_run_sources(run_id);

-- Annunci trovati da ogni robot
CREATE TABLE robot_job_ads (
    robot_id    BIGINT     NOT NULL REFERENCES search_robots(id) ON DELETE CASCADE,
    job_ad_id   BIGINT     NOT NULL REFERENCES job_ads(id) ON DELETE CASCADE,
    run_id      BIGINT     REFERENCES robot_runs(id) ON DELETE SET NULL,
    found_at    TIMESTAMP  NOT NULL DEFAULT NOW(),
    PRIMARY KEY (robot_id, job_ad_id)
);
CREATE INDEX idx_robot_job_ads_found ON robot_job_ads(robot_id, found_at DESC);
