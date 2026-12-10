-- Fonti da cui i robot possono prendere gli annunci (i connettori arrivano nelle fasi 2 e 4)
CREATE TABLE job_sources (
    code          VARCHAR(30)  PRIMARY KEY,
    name          VARCHAR(100) NOT NULL,
    description   VARCHAR(255),
    requires_key  BOOLEAN      NOT NULL DEFAULT FALSE,
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order    INT          NOT NULL DEFAULT 100
);

INSERT INTO job_sources (code, name, description, requires_key, sort_order) VALUES
 ('ADZUNA',    'Adzuna',    'Aggregatore di annunci, copre Italia ed Europa',   TRUE,  1),
 ('JOOBLE',    'Jooble',    'Aggregatore di annunci, copre Italia ed Europa',   TRUE,  2),
 ('REMOTIVE',  'Remotive',  'Offerte di lavoro da remoto (internazionali)',     FALSE, 3),
 ('ARBEITNOW', 'Arbeitnow', 'Offerte europee, molte da remoto',                 FALSE, 4);
