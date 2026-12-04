-- El borrador no habilita el registro ni presume aprobacion de la politica.
CREATE TABLE visitantes_configuracion (
    id BIGINT PRIMARY KEY,
    version BIGINT NOT NULL DEFAULT 0,
    habilitado BOOLEAN NOT NULL DEFAULT FALSE,
    responsable VARCHAR(160) NOT NULL,
    contacto VARCHAR(200) NOT NULL,
    telefono VARCHAR(60) NOT NULL,
    politica_texto TEXT NOT NULL,
    actualizado_en TIMESTAMP WITH TIME ZONE,
    actualizado_por VARCHAR(255),
    CONSTRAINT ck_visitantes_configuracion_unica CHECK (id = 1),
    CONSTRAINT ck_visitantes_configuracion_version CHECK (version >= 0),
    CONSTRAINT ck_visitantes_configuracion_politica CHECK (char_length(politica_texto) <= 12000),
    CONSTRAINT ck_visitantes_configuracion_habilitada CHECK (
        NOT habilitado OR (
            length(btrim(responsable)) > 0 AND length(btrim(contacto)) > 0
            AND length(btrim(telefono)) > 0 AND length(btrim(politica_texto)) > 0
        )
    ),
    CONSTRAINT ck_visitantes_configuracion_auditoria CHECK (
        (actualizado_en IS NULL AND actualizado_por IS NULL AND NOT habilitado)
        OR (actualizado_en IS NOT NULL AND actualizado_por IS NOT NULL AND length(btrim(actualizado_por)) > 0)
    )
);

INSERT INTO visitantes_configuracion (id, version, habilitado, responsable, contacto, telefono, politica_texto)
VALUES (1, 0, FALSE, 'Laboratorios Novum S.A.S.', '', '', $politica$
El responsable identificado en este formulario recolecta y utiliza los datos suministrados para registrar ingresos y salidas, identificar la visita y su motivo, coordinar la recepción y apoyar el control de acceso a la planta. Los datos no se utilizarán para publicidad ni para finalidades incompatibles con este registro.

La información se almacena en el sistema de Gestión Humana y su consulta se limita al personal autorizado para estas funciones. Los campos identificados como opcionales pueden dejarse vacíos.

La imagen de la firma es opcional y requiere una autorización específica e independiente. Puede continuar sin firmar. Si la aporta, se conservará como constancia de los datos registrados; no certifica ni autentica por sí sola su identidad.

Puede conocer, consultar gratuitamente, actualizar y rectificar sus datos; solicitar prueba de la autorización y conocer el uso de su información; y pedir la revocatoria o supresión cuando proceda. Dirija sus solicitudes al responsable mediante los datos de contacto mostrados junto a esta política, indicando su identificación y el objeto de la solicitud. También puede presentar quejas ante la Superintendencia de Industria y Comercio después de agotar el trámite de consulta o reclamo ante el responsable.

La conservación se limita al tiempo razonable y necesario para estas finalidades y a las obligaciones legales o contractuales aplicables. Esta política rige desde su publicación en el formulario; sus cambios se informarán por este mismo medio antes de nuevas recolecciones.
$politica$);
