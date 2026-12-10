-- Paesi, regioni e province selezionabili nei robot
CREATE TABLE countries (
    code        VARCHAR(2)      PRIMARY KEY,           -- ISO 3166-1 alpha-2
    name        VARCHAR(100) NOT NULL,
    sort_order  INT          NOT NULL DEFAULT 100
);

CREATE TABLE regions (
    id            SERIAL       PRIMARY KEY,
    country_code  VARCHAR(2)      NOT NULL REFERENCES countries(code),
    name          VARCHAR(100) NOT NULL,
    UNIQUE (country_code, name)
);

CREATE TABLE provinces (
    id         SERIAL       PRIMARY KEY,
    region_id  INT          NOT NULL REFERENCES regions(id),
    code       VARCHAR(4)   NOT NULL,                -- sigla (es. MI)
    name       VARCHAR(100) NOT NULL,
    UNIQUE (region_id, code)
);

INSERT INTO countries (code, name, sort_order) VALUES
 ('IT', 'Italia', 1),
 ('AT', 'Austria', 100), ('BE', 'Belgio', 100), ('BG', 'Bulgaria', 100), ('CY', 'Cipro', 100),
 ('HR', 'Croazia', 100), ('DK', 'Danimarca', 100), ('EE', 'Estonia', 100), ('FI', 'Finlandia', 100),
 ('FR', 'Francia', 100), ('DE', 'Germania', 100), ('GR', 'Grecia', 100), ('IE', 'Irlanda', 100),
 ('IS', 'Islanda', 100), ('LV', 'Lettonia', 100), ('LT', 'Lituania', 100), ('LU', 'Lussemburgo', 100),
 ('MT', 'Malta', 100), ('NO', 'Norvegia', 100), ('NL', 'Paesi Bassi', 100), ('PL', 'Polonia', 100),
 ('PT', 'Portogallo', 100), ('GB', 'Regno Unito', 100), ('CZ', 'Repubblica Ceca', 100), ('RO', 'Romania', 100),
 ('SK', 'Slovacchia', 100), ('SI', 'Slovenia', 100), ('ES', 'Spagna', 100), ('SE', 'Svezia', 100),
 ('CH', 'Svizzera', 100), ('HU', 'Ungheria', 100);

INSERT INTO regions (country_code, name) VALUES
 ('IT', 'Abruzzo'), ('IT', 'Basilicata'), ('IT', 'Calabria'), ('IT', 'Campania'), ('IT', 'Emilia-Romagna'),
 ('IT', 'Friuli-Venezia Giulia'), ('IT', 'Lazio'), ('IT', 'Liguria'), ('IT', 'Lombardia'), ('IT', 'Marche'),
 ('IT', 'Molise'), ('IT', 'Piemonte'), ('IT', 'Puglia'), ('IT', 'Sardegna'), ('IT', 'Sicilia'),
 ('IT', 'Toscana'), ('IT', 'Trentino-Alto Adige'), ('IT', 'Umbria'), ('IT', 'Valle d''Aosta'), ('IT', 'Veneto');

INSERT INTO provinces (region_id, code, name)
SELECT r.id, p.code, p.name
FROM (VALUES
 ('Abruzzo','AQ','L''Aquila'), ('Abruzzo','CH','Chieti'), ('Abruzzo','PE','Pescara'), ('Abruzzo','TE','Teramo'),
 ('Basilicata','MT','Matera'), ('Basilicata','PZ','Potenza'),
 ('Calabria','CS','Cosenza'), ('Calabria','CZ','Catanzaro'), ('Calabria','KR','Crotone'),
 ('Calabria','RC','Reggio Calabria'), ('Calabria','VV','Vibo Valentia'),
 ('Campania','AV','Avellino'), ('Campania','BN','Benevento'), ('Campania','CE','Caserta'),
 ('Campania','NA','Napoli'), ('Campania','SA','Salerno'),
 ('Emilia-Romagna','BO','Bologna'), ('Emilia-Romagna','FC','Forlì-Cesena'), ('Emilia-Romagna','FE','Ferrara'),
 ('Emilia-Romagna','MO','Modena'), ('Emilia-Romagna','PC','Piacenza'), ('Emilia-Romagna','PR','Parma'),
 ('Emilia-Romagna','RA','Ravenna'), ('Emilia-Romagna','RE','Reggio Emilia'), ('Emilia-Romagna','RN','Rimini'),
 ('Friuli-Venezia Giulia','GO','Gorizia'), ('Friuli-Venezia Giulia','PN','Pordenone'),
 ('Friuli-Venezia Giulia','TS','Trieste'), ('Friuli-Venezia Giulia','UD','Udine'),
 ('Lazio','FR','Frosinone'), ('Lazio','LT','Latina'), ('Lazio','RI','Rieti'), ('Lazio','RM','Roma'), ('Lazio','VT','Viterbo'),
 ('Liguria','GE','Genova'), ('Liguria','IM','Imperia'), ('Liguria','SP','La Spezia'), ('Liguria','SV','Savona'),
 ('Lombardia','BG','Bergamo'), ('Lombardia','BS','Brescia'), ('Lombardia','CO','Como'), ('Lombardia','CR','Cremona'),
 ('Lombardia','LC','Lecco'), ('Lombardia','LO','Lodi'), ('Lombardia','MB','Monza e della Brianza'),
 ('Lombardia','MI','Milano'), ('Lombardia','MN','Mantova'), ('Lombardia','PV','Pavia'),
 ('Lombardia','SO','Sondrio'), ('Lombardia','VA','Varese'),
 ('Marche','AN','Ancona'), ('Marche','AP','Ascoli Piceno'), ('Marche','FM','Fermo'),
 ('Marche','MC','Macerata'), ('Marche','PU','Pesaro e Urbino'),
 ('Molise','CB','Campobasso'), ('Molise','IS','Isernia'),
 ('Piemonte','AL','Alessandria'), ('Piemonte','AT','Asti'), ('Piemonte','BI','Biella'), ('Piemonte','CN','Cuneo'),
 ('Piemonte','NO','Novara'), ('Piemonte','TO','Torino'), ('Piemonte','VB','Verbano-Cusio-Ossola'), ('Piemonte','VC','Vercelli'),
 ('Puglia','BA','Bari'), ('Puglia','BR','Brindisi'), ('Puglia','BT','Barletta-Andria-Trani'),
 ('Puglia','FG','Foggia'), ('Puglia','LE','Lecce'), ('Puglia','TA','Taranto'),
 ('Sardegna','CA','Cagliari'), ('Sardegna','NU','Nuoro'), ('Sardegna','OR','Oristano'),
 ('Sardegna','SS','Sassari'), ('Sardegna','SU','Sud Sardegna'),
 ('Sicilia','AG','Agrigento'), ('Sicilia','CL','Caltanissetta'), ('Sicilia','CT','Catania'), ('Sicilia','EN','Enna'),
 ('Sicilia','ME','Messina'), ('Sicilia','PA','Palermo'), ('Sicilia','RG','Ragusa'), ('Sicilia','SR','Siracusa'),
 ('Sicilia','TP','Trapani'),
 ('Toscana','AR','Arezzo'), ('Toscana','FI','Firenze'), ('Toscana','GR','Grosseto'), ('Toscana','LI','Livorno'),
 ('Toscana','LU','Lucca'), ('Toscana','MS','Massa-Carrara'), ('Toscana','PI','Pisa'), ('Toscana','PO','Prato'),
 ('Toscana','PT','Pistoia'), ('Toscana','SI','Siena'),
 ('Trentino-Alto Adige','BZ','Bolzano'), ('Trentino-Alto Adige','TN','Trento'),
 ('Umbria','PG','Perugia'), ('Umbria','TR','Terni'),
 ('Valle d''Aosta','AO','Aosta'),
 ('Veneto','BL','Belluno'), ('Veneto','PD','Padova'), ('Veneto','RO','Rovigo'), ('Veneto','TV','Treviso'),
 ('Veneto','VE','Venezia'), ('Veneto','VI','Vicenza'), ('Veneto','VR','Verona')
) AS p(region, code, name)
JOIN regions r ON r.country_code = 'IT' AND r.name = p.region;
