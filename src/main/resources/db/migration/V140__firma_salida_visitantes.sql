-- La firma de salida es independiente de la evidencia de ingreso y no se atribuye al historico.
ALTER TABLE registro_visitante
    ADD COLUMN firma_salida_contenido BYTEA,
    ADD COLUMN firma_salida_sha256 VARCHAR(64),
    ADD COLUMN firma_salida_autorizacion_texto TEXT,
    ADD COLUMN firma_salida_version VARCHAR(40),
    ADD COLUMN firma_salida_aceptada_en TIMESTAMP WITH TIME ZONE;

ALTER TABLE registro_visitante
    ADD CONSTRAINT ck_registro_visitante_firma_salida CHECK (
        (CASE WHEN firma_salida_contenido IS NULL THEN
            firma_salida_sha256 IS NULL
            AND firma_salida_autorizacion_texto IS NULL
            AND firma_salida_version IS NULL
            AND firma_salida_aceptada_en IS NULL
        ELSE
            estado = 'SALIO'
            AND octet_length(firma_salida_contenido) BETWEEN 1 AND 131072
            AND firma_salida_sha256 IS NOT NULL AND firma_salida_sha256 ~ '^[0-9a-f]{64}$'
            AND firma_salida_autorizacion_texto IS NOT NULL
            AND length(btrim(firma_salida_autorizacion_texto)) > 0
            AND firma_salida_version IS NOT NULL AND length(btrim(firma_salida_version)) > 0
            AND firma_salida_aceptada_en IS NOT NULL
            AND firma_salida_aceptada_en = salida_registrada_en
        END) IS TRUE
    );
