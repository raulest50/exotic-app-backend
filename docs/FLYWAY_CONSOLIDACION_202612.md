# Linea consolidada schema-v1-202612

Esta linea tiene un corte historico en **V137**. Es independiente de
`db/migration` y de `schema-v1`; no modifica sus SQL ni sus historiales. V138 y
los cambios concurrentes de visitantes no pertenecen al corte. Los incrementos
posteriores de esta linea seran nuevas migraciones V002 y siguientes; no se
copiaran automaticamente migraciones de otras lineas.

Los incrementos actuales de `db/migration-v1-202612` son:

| Incremento | Cambio | Equivalente en la linea historica |
| --- | --- | --- |
| V002 | Roles de ruta de proceso por etapa | V139 |
| V003 | Configuracion de privacidad de visitantes | V138 |
| V004 | Firma opcional al confirmar salida de visitantes | V140 |
| V005 | Asignacion estructurada de cargos de personal y ocupacion UNA/VARIAS | V141 |
| V006 | Clave interna generada y documento tipado editable de personal | V142 |
| V007 | Documento tipado de usuarios, auditoria de correccion vinculada y snapshots ampliados | V143 |

V003 conserva el SQL revisado de V138 en una migracion independiente; crea
`visitantes_configuracion` y su borrador deshabilitado sin modificar visitas
historicas. No altera la raiz V001, `lineage.json`, V002 ni el archivo V137.
Cada base ejecuta solo la ubicacion de su linea. La instalacion nueva aplica
V001, V002 y V003; una base ya adoptada en V1 agrega V002 y V003 conservando
su baseline y archivo. No necesita volver a preparar ni baselinar la adopcion.
Hibernate permanece en `validate` y requiere la tabla de configuracion antes
de completar el arranque. La admision y el ensayo de deployment deben reconocer
estos incrementos y verificar el primer arranque y un reinicio sin pendientes;
la presencia de V003 en el repositorio no acredita su ejecucion en staging.

V004 agrega la evidencia de firma de salida en columnas independientes, sin
modificar registros ni firmas de ingreso anteriores. Es equivalente a V140 de
la linea historica y se aplica exclusivamente en la ubicacion consolidada,
despues de V003. Su presencia local no acredita aplicacion a ninguna base ni
admision de una imagen; esas comprobaciones pertenecen al despliegue autorizado.

V005 agrega el vinculo nullable de cada trabajador con un cargo, su version de
asignacion, la politica de ocupacion del cargo (VARIAS por defecto) y un historial
inmutable por lote. No asocia textos antiguos por coincidencia ni convierte la
cuenta responsable del cargo en un ocupante. La FK impide eliminar cargos
ocupados; los triggers verifican la capacidad UNA y las transiciones de version
usando el mismo singleton que serializa los guardados del organigrama. Inicializa
ese estado tecnico solo si falta, sin alterar revisiones existentes. Su SQL es
equivalente a V141 de la linea historica y no modifica V001 ni sus huellas.
La aplicacion a bases, su ensayo y la admision de deployment quedan pendientes;
la compilacion local no comprueba la ejecucion de estas migraciones.

V006 separa el documento editable de la clave interna de personal, conservando
todos los identificadores y referencias existentes. Agrega tipo y numero de
identificacion unicos por pareja, copia el documento legado y habilita IDENTITY
para las altas nuevas. Es equivalente a V142; requiere frontend y backend
coordinados. El contrato, los supuestos de compatibilidad y la validacion
pendiente se detallan en [PERSONAL_IDENTIFICACION.md](PERSONAL_IDENTIFICACION.md).

V007 agrega tipo y numero a User sin alterar su clave interna ni borrar la cedula
historica; los valores legados desconocidos conservan ambos campos nuevos NULL.
Incluye auditoria append-only y amplitud para snapshots nuevos de identificacion.
No modifica firmas, hashes o asociaciones existentes ni fuerza coincidencias entre
datos legados. Es equivalente a V143; requiere ensayo y activacion coordinada.

El manifiesto `docs/flyway/consolidacion-v1-202612.manifest.json` registra la
evidencia disponible al preparar la raiz. Los resultados posteriores de CI y
la adopcion real se registran en el repositorio de deployment,
`docs/operations/mps-of-migrations-2026-12-03.md`; no se modifica una raiz
publicada para actualizar su estado operativo.

La instalacion nueva ejecuta
`db/migration-v1-202612/V001__esquema_actual_consolidado_202612.sql`. La adopcion
de staging conserva las tablas de negocio y registra una baseline V1 solamente
despues de comprobar una procedencia expresamente preparada por el operador.
No ejecuta esa raiz SQL sobre las tablas existentes. La raiz representa DDL:
no debe repetir la reclasificacion de visitantes de V136 ni el vaciado de
borradores de V137. La inicializacion de catalogos tecnicos de una instalacion
nueva requiere una operacion especifica del corte; el bootstrap antiguo de
`bootstrap-v1` no se da por compatible.

## Configuracion

Activar exclusivamente `schema-v1-202612`, nunca junto con `schema-v1`.
El perfil mantiene Flyway habilitado, Hibernate `validate`, ubicacion exclusiva,
validacion estricta, `baseline-on-migrate=false`, `clean-disabled=true` y
`out-of-order=false`. El guard verifica tambien estos limites en el objeto
Flyway efectivo; un override incompatible impide el arranque.

La unica autorizacion temporal para completar una adopcion pendiente es
`EXOTIC_SCHEMA_202612_STAGING_ADOPTION_ENABLED=true`. Su valor predeterminado es
`false`. Solo es necesaria si falta `public.flyway_schema_history` y existe el
archivo completo y reconocido. Los perfiles `prod` y `production` impiden ese
paso. La comprobacion adicional de la base exige `current_database()` igual a
`exotic_staging`, incluido en el contrato del artefacto. Esto no autoriza operar
produccion ni reiniciar la VM.

## Manifiesto runtime

El artefacto debe incluir
`src/main/resources/db/migration-v1-202612/lineage.json`, con estas claves exactas:

```json
{
  "schemaVersion": 1,
  "line": "schema-v1-202612",
  "rootScript": "V001__esquema_actual_consolidado_202612.sql",
  "rootSha256": "<SHA-256 de la raiz SQL normalizada a LF>",
  "sourceVersion": "137",
  "sourceHistorySha256": "<SHA-256 del historial staging V137 canonico>",
  "sourceSchemaSha256": "<huella DDL live V137 del control helper>",
  "adoptionDatabase": "exotic_staging"
}
```

Los valores entre angulos son explicativos y no son validos en el archivo real.
Las tres huellas deben ser 64 caracteres hexadecimales en minusculas. No usar
huellas inventadas ni rellenarlas a partir de un esquema V138. El guard calcula
la huella del SQL del propio artefacto reemplazando CRLF por LF; rechaza CR
aislados y cualquier diferencia respecto de `rootSha256`.

La evidencia ampliada del corte, equivalencia DDL, herramientas, excepciones
de normalizacion revisadas y comandos/resultados corresponde a
`docs/flyway/consolidacion-v1-202612.manifest.json`. Ese documento no sustituye el
recurso runtime. La huella `sourceSchemaSha256` corresponde al esquema live V137
antes del archivo e incluye el historial publico segun el control helper. La
equivalencia con la raiz se demuestra externamente excluyendo el historial y
normalizando solo las diferencias revisadas de representacion. **El guard no
ejecuta pg_dump ni demuestra por si solo esa equivalencia**: comprueba que la
atestacion del operador coincide con la incluida en el artefacto.

## Archivo y marcador del operador

La adopcion requiere estos nombres fijos:

- `flyway_archive_v137.flyway_schema_history`: tabla historica original movida
  intacta, incluidas sus columnas, filas, checksums y metadatos.
- `flyway_archive_v137.schema_line_adoption`: exactamente una fila con el
  contrato siguiente.

```sql
CREATE TABLE flyway_archive_v137.schema_line_adoption (
    line_id TEXT PRIMARY KEY CHECK (line_id = 'schema-v1-202612'),
    environment TEXT NOT NULL CHECK (environment = 'staging'),
    database_name TEXT NOT NULL CHECK (database_name = 'exotic_staging'),
    source_version TEXT NOT NULL CHECK (source_version = '137'),
    source_history_sha256 TEXT NOT NULL CHECK (source_history_sha256 ~ '^[a-f0-9]{64}$'),
    source_schema_sha256 TEXT NOT NULL CHECK (source_schema_sha256 ~ '^[a-f0-9]{64}$'),
    root_sha256 TEXT NOT NULL CHECK (root_sha256 ~ '^[a-f0-9]{64}$'),
    prepared_at TIMESTAMPTZ NOT NULL,
    prepared_by TEXT NOT NULL CHECK (length(btrim(prepared_by)) > 0)
);
```

`line_id`, entorno, base, version y huellas deben coincidir exactamente con el
artefacto y la base conectada. El guard verifica la existencia de ambas tablas,
la unica fila del marcador y la huella calculada del historial archivado en cada
arranque adoptado. No existe un marcador generico que permita baselinar cualquier
base. Un esquema de archivo incompleto impide el arranque.

La canonizacion del historial coincide con el pipeline de deployment: ordenar
por `installed_rank` y concatenar, en UTF-8, los seis campos siguientes con TAB
como separador y LF despues de **cada** fila, incluida la ultima:

```text
installed_rank<TAB>version<TAB>type<TAB>script<TAB>checksum-o-vacio<TAB>true<LF>
```

Los checksums son enteros con signo, sin reformatearlos. Se exige exito de todas
las filas, ranks positivos crecientes, versiones enteras crecientes, tipos SQL o
un unico BASELINE inicial reconocido, scripts coherentes con su version y
ultima version exactamente 137. La canonizacion no incluye `installed_by`,
`installed_on`, descripcion o duracion: esas columnas permanecen intactas en la
tabla y en el respaldo completo, pero no forman parte del hash de seis campos.

## Secuencia operativa

1. Conservar un respaldo nativo completo de staging V135, objetos grandes y
   uploads; verificar su integridad y recuperacion antes del cambio sensible.
   Inventariar los borradores afectados por V137. Conservar el historial original.
2. Llevar staging a V137 por su linea historica, con el artefacto exacto aprobado.
   Validar migraciones, Hibernate y salud. No adoptar una base parcialmente
   migrada ni incluir V138 concurrente.
3. Instalar la nueva raiz en una base desechable y demostrar la equivalencia con
   V137 efectivo. Fijar las huellas verificadas en ambos manifiestos. El pipeline
   debe inventariar la nueva ubicacion y reconocer la adopcion como cambio de
   linea, no como una transicion numerica descendente de V137 a V1.
4. En una ventana exclusivamente de staging, detener escritores y excluir los
   ajenos al backend. Obtener un respaldo completo de V137 y uploads. Repetir
   las comprobaciones de version, historial, DDL y artefacto inmediatamente antes
   de preparar el archivo.
5. En una transaccion SQL del operador, comprobar la base `exotic_staging` y que
   no existe el esquema de archivo; crear `flyway_archive_v137`; mover la tabla
   original mediante `ALTER TABLE public.flyway_schema_history SET SCHEMA
   flyway_archive_v137`; crear el marcador e insertar la unica fila con las
   huellas verificadas, hora e identidad del operador. No actualizar filas del
   historial, recalcular sus checksums ni insertar manualmente filas de Flyway.
6. Restringir el esquema de archivo y sus tablas al operador. El usuario de la
   aplicacion necesita USAGE y SELECT para verificar la procedencia, pero no
   debe disponer de escritura alli. Si comparte propietario con el operador,
   los REVOKE no convierten el archivo en inmutable frente al propietario:
   documentar ese limite y conservar evidencia externa.
7. Arrancar el artefacto autorizado con el perfil nuevo y la autorizacion temporal
   de staging. El guard verifica la evidencia y, solo al faltar el historial
   publico, llama al API `Flyway.baseline()` con version 1 y el marcador estandar
   `<< Flyway Baseline >>`. Despues aplica `migrate()` y las verificaciones
   ordinarias. La raiz V1 queda por debajo de la baseline y no se ejecuta.
8. Verificar historial nuevo, salud, cantidades e invariantes del negocio,
   archivos y preservacion del historial archivado. Los arranques siguientes
   verifican la misma procedencia y no necesitan habilitar de nuevo la adopcion.
   El primer candidato inmutable del panel conserva el flag publico `true` en
   su snapshot; el guard solo lo consulta cuando falta el historial publico.
   Retirarlo requiere un nuevo snapshot revisado con el flag `false`, sin editar
   configuracion privada ni reescribir solicitudes historicas. El ensayo CI
   comprueba expresamente el segundo arranque sin esa autorizacion.

El archivo SQL del operador y `Flyway.baseline()` son pasos distintos: no forman
una unica transaccion. La pausa de escritores, el respaldo, la evidencia durable
y el rechazo de estados intermedios hacen posible recuperarse. Esta guia no
ejecuta ni autoriza por si sola la operacion remota.

## Reversion y respaldos posteriores

Antes de aplicar cualquier V002 o posterior de esta linea, se puede detener
staging, conservar tambien el historial publico nuevo y devolver la tabla
historica original a `public`, recuperando el artefacto y perfil historicos. Si
falla la preparacion SQL antes del commit, basta su rollback. Si falla el arranque
posterior, no se debe borrar evidencia para forzarlo. Una V002 o posterior exige
una recuperacion que contemple sus cambios; intercambiar historiales ya no basta.

Mantener respaldos nativos completos que incluyan `public`, el esquema de archivo,
los objetos grandes y uploads. Comprobarlos mediante restauracion aislada con el
artefacto compatible. La restauracion en otra base con un nombre diferente sera
rechazada por el contrato de adopcion; requiere una operacion de recuperacion
explicitamente disenada, no editar silenciosamente la procedencia.

El import de la aplicacion conserva su rechazo a cruces de lineas por prefijos
de historial. No usarlo para convertir respaldos historicos a esta linea. Su
inspeccion actual solo lee el historial publico; un import especial que valide
tambien archivo/procedencia queda pendiente si se necesita. No se declara
soporte de ese recorrido con el guard de arranque solamente.

## Alcance de validacion y modelo

La implementacion del guard no acredita que la equivalencia, adopcion remota o
recuperacion se hayan ejecutado: consultar la evidencia del manifiesto del corte.
No modifica migraciones historicas, el guard `schema-v1`, V138 ni codigo de
visitantes. No se crearon ni ejecutaron suites como parte de este componente.
La inspeccion local de Gaphor no encontro referencias a Flyway o esta linea;
la nueva responsabilidad de procedencia se mantiene en configuracion de arranque.
La sincronizacion de cualquier representacion visual permanece bajo mantenimiento
manual del usuario.
