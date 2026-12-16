# Identificación del personal — 16 de diciembre de 2026

## Contrato implementado

`IntegrantePersonal.id` pasa a ser una clave interna estable generada mediante
IDENTITY. Se conservan todos los valores históricos y sus referencias. Los
valores existentes coinciden inicialmente con el documento anterior, pero ya no
se modifican al corregirlo. Las altas nuevas no reciben `id` del cliente.

El documento se representa mediante `tipoIdentificacion` (CC, CE, PASAPORTE o PPT)
y `numeroIdentificacion` (texto, hasta 30 caracteres). Ambos son obligatorios.
Se recortan espacios exteriores y se normaliza a mayúsculas; CC/CE/PPT admiten
dígitos y PASAPORTE letras ASCII y dígitos. Son validaciones técnicas del producto,
no comprobaciones de identidad ni requisitos legales verificados. La unicidad es
por tipo y número; se conservan los ceros iniciales de los documentos nuevos.
El enum es común a User y Personal en `model/commons/TipoIdentificacion.java`.

El alta rechaza `id` explícito. La edición usa la clave interna de la ruta y
permite corregir tipo y número sin cambiarla; si se incluye `id` en el cuerpo,
debe coincidir con la ruta. Los duplicados se rechazan con HTTP 409, tanto en la
comprobación previa como ante una carrera detectada por la restricción de BD.
Los cambios de documento se registran en la documentación transaccional existente.

Resumen, detalle, asignación de cargos y referencia actual del empleado en
Permisos exponen ambos campos. Las búsquedas de Personal, Asignación y Horas Extra
usan el documento. Rutas, selección, relaciones, permisos y hashes conservan el
identificador interno. No hay vinculación automática con una cuenta por documento.

El frontend incorpora selector de tipo y número editable en alta y detalle.
Consulta, asignaciones, historial, selector de integrantes, Horas Extra y BI
muestran el documento explícito. Se conserva la reducción de espaciado solicitada
para la fila de Asignación. El Excel de BI incluye tipo y número actual en columnas
separadas; el número se escribe como texto.

Los hashes y firmas existentes no se recalculan. En Permisos, el documento actual
se presenta como referencia actual fuera del contenido canónico firmado; no se
afirma que sea el documento vigente al firmar. La identificación conservada en
las firmas de usuarios sigue siendo su snapshot original. Una identificación
histórica adicional requeriría un contrato versionado independiente.

## Migraciones y despliegue

- Histórica: `src/main/resources/db/migration/V142__identificacion_personal.sql`.
- Consolidada: `src/main/resources/db/migration-v1-202612/V006__identificacion_personal.sql`.
- User/auditoría histórica: `src/main/resources/db/migration/V143__identificacion_usuarios_vinculada.sql`.
- User/auditoría consolidada: `src/main/resources/db/migration-v1-202612/V007__identificacion_usuarios_vinculada.sql`.

V142 y V006 son equivalentes. Bloquean `integrante_personal` durante la conversión,
añaden columnas y restricciones, copian `id::text` al número y asignan CC como
convención de compatibilidad con el formulario anterior. Esa convención no verifica
el tipo real de cada persona ni recupera ceros que ya se perdieron al guardar números.
No renumeran claves ni modifican referencias o historial firmado.

La identidad empieza por encima del mayor identificador existente, o en 1 en una
tabla vacía. Los controles previos rechazan IDs históricos negativos y agotamiento
de BIGINT. No se modifican raíces, lineage, checksums aplicados, configuración de
Flyway ni Hibernate `validate`.

Frontend y backend requieren despliegue coordinado: los clientes anteriores envían
la cédula como `id`, que la API nueva rechaza. La aplicación de estas migraciones y
la activación de los artefactos quedan pendientes. Un rollback de la aplicación
no revierte automáticamente los datos, columnas o secuencia; el backend antiguo
no es compatible con las altas sobre el esquema nuevo sin una estrategia revisada.
El ensayo y la admisión de deployment deben comprobar el incremento correspondiente.

V143/V007 son una segunda pareja equivalente. Añaden documento tipado a `users`;
las cédulas positivas se copian como CC por convención de compatibilidad. Valores
NULL, cero o negativos dejan ambos campos nuevos NULL, sin inventar una identidad.
Se conserva la columna `users.cedula`, nullable y sin mapeo ORM, únicamente como
legado; no se actualiza al corregir el documento. Las altas nuevas requieren tipo
y número válidos y dejan esa columna antigua NULL. Por ello, tras esas altas el
rollback requiere un backend compatible: el anterior puede fallar al cargar
`cedula` NULL en su campo Java primitivo. No rellenarla artificialmente para
disimular esa incompatibilidad.

No se infieren ni cambian asociaciones en la migración. La igualdad entre
documentos y la cuenta única se verifican en el servicio al vincular; no hay un
trigger global que bloquee el despliegue por discrepancias legadas. Se amplían a
60 caracteres tres snapshots para que las firmas nuevas conserven tipo y número
completo. No se reescribe evidencia histórica.

## Revisión de User

`src/main/java/exotic/app/planta/model/users/User.java` conserva `Long id` con
`@GeneratedValue(IDENTITY)` y ahora incorpora tipo y número de identificación.
`cedula` deja de ser un campo del modelo y de las respuestas de usuario. `/me`,
los responsables de área y las opciones de cuentas en Permisos exponen los nuevos
campos. Los formularios, visores y búsquedas usan el documento textual; no lo
convierten a Number. Usuarios de legado sin documento pueden seguir autenticándose,
pero deben completarlo antes de vincular o generar evidencia que lo requiera.

## Corrección coordinada con confirmación

El vínculo opcional permanece explícito mediante `usuario_id`. Una cuenta nueva
solo se vincula si tipo y número coinciden y no está asociada a otro integrante.
Cambiar únicamente jefe o motivo de una configuración existente no revalida como
vínculo nuevo una discrepancia legada; el documento se corrige mediante el flujo
explícito siguiente. No se sincroniza el nombre, correo, estado, accesos ni firmas.

Al guardar un perfil con un documento diferente de cualquiera de los dos lados,
el servidor devuelve HTTP 409 con `code=IDENTIFICACION_PROPAGACION_REQUERIDA` y
`propagacion`: IDs, nombres, documento actual de cada lado y documento nuevo.
Los editores de Usuarios y Personal muestran `ConfirmarIdentificacionDialog` con
esos datos. Cancelar conserva el borrador local y no guarda ningún campo del perfil.
Confirmar reenvía el payload congelado y `confirmacionIdentificacion` con el mismo
objeto revisado. La actualización completa se ejecuta en una única transacción.

El backend vuelve a comprobar actor activo, permisos actuales en ambos módulos,
vínculo, documentos y unicidad bajo bloqueos User→Personal. Una confirmación no
es un booleano ni permite omitir permisos. Si algo cambió, devuelve 409 con
`code=IDENTIFICACION_PROPAGACION_DESACTUALIZADA` y exige una revisión nueva. Una
cuenta vinculada a varios integrantes impide la corrección; no se elige uno ni se
modifican todos. `@DynamicUpdate` evita que actualizaciones de otros atributos
reescriban documentos que no cambiaron.

Guardar el perfil integral de un vínculo legado discordante puede exigir esa
reconciliación y permisos de ambos módulos aunque solo se quisiera corregir otro
campo. El editor de User permite guardar datos válidos sin cambios locales para
revisar explícitamente esa situación. No se promete edición independiente de los
documentos vinculados.

La autorización de origen es Usuarios/GESTION_USUARIOS nivel 1 (o MAIN legado), o
Gestión Humana/CONSULTA nivel 1 (o MAIN); propagar exige ambas. Se conserva el
acceso de incorporación para altas de Personal. El actor procede de autenticación,
no del parámetro `usuarioResponsable` suministrado por el navegador.

`IdentificacionVinculadaService` centraliza normalización, bloqueos y corrección;
`IdentificacionCambioDTOs` define el contrato. `IdentificacionCambioEvento` y
`IdentificacionCambioEventoRepo` conservan actor, fecha, origen, IDs y snapshots
anteriores/nuevos en `identidad_cambio_evento`, protegida frente a UPDATE, DELETE y
TRUNCATE. Un fallo de cualquier escritura revierte documento, perfil y auditoría.
Los cambios de Personal también generan su documento transaccional habitual.

Frontend: `src/features/identificacion/types.ts` reúne tipos, etiquetas, validación
y lectura de conflictos; `ConfirmarIdentificacionDialog.tsx` es compartido por
`EditarUsuario.tsx` y `ConsultaDePersonal.tsx`. `CreateUser.tsx` captura tipo y
número; `PermisosConfiguracion.tsx` comprueba coincidencia al cambiar de cuenta.
Los selectores, responsables de área y editor de firma visual muestran el nuevo
documento. No se crean cuentas ni vínculos automáticamente.
Las rutas de actualización existentes se conservan, pero cambian sus DTO y los
datos de usuario de `/me`: la API nueva no recibe `cedula` numérica para altas o
ediciones. La suite contractual de `exotic-app-e2e`, que inspecciona las fuentes
Java/TypeScript, requiere revisar estos contratos; no se ha ejecutado en esta tarea.

## Validación y límites

- `gradlew.bat build -x test compileTestJava`: correcto con el JDK 21 instalado;
  compila fuentes de pruebas, sin ejecutarlas. Java 25 predeterminado no permite
  iniciar correctamente Gradle 8.7; la selección de Java 21 se limita al comando.
- `bun run lint` y `bun run vite build`: correctos. Persiste el aviso anterior
  de tamaño de bundle.
  Se retiró una supresión obsoleta de CreateUser mediante
  `bun run lint:suppressions:prune`; no se añadieron supresiones.
- `bunx tsc --noEmit --project tsconfig.json`: diagnóstico detenido por el TS6305
  previo de `src/utils/appVersion.d.ts`; no acredita comprobación global de tipos.
- Revisión manual de los componentes reales con API simulada y datos ficticios:
  rechazo de letras en CC, alta PASAPORTE normalizada sin enviar PK, consulta con
  ceros iniciales, edición CC→CE conservando el ID de ruta y visualización en
  Asignación. Consola sin errores ni advertencias. La entrada temporal se retira.
- Ampliación User/Personal: modal desde ambos editores, cancelación sin guardado,
  confirmación con ambos documentos, payload congelado, manejo de 409 desactualizado
  sin guardar y bloqueo de cuenta con documento diferente al vincular. Esta evidencia
  corresponde a UI con API simulada, no demuestra transacciones ni concurrencia reales.
- Revisión de fuentes de las migraciones por Hayt e Irulan; no se ejecutó SQL,
  Flyway, suites, consultas de BD ni despliegues. Quedan pendientes la aplicación
  real, el primer ID generado, duplicados concurrentes, corrección con FKs intactas,
  respaldo/restauración y la generación/renderizado de PDF y Excel reales.
  V143/V007 y el coordinador fueron revisados también por Irulan sin hallazgos
  bloqueantes por lectura. No se ejecutaron suites; cuatro fixtures Java se
  adaptaron a los campos nuevos y sus fuentes compilaron.

## Gaphor

El modelo local representa el proceso «Gestion Humana - Tramites» y sus actores,
pero no los atributos de estas entidades ni estos formularios. La separación no
modifica ese proceso. No se ha editado `ExoticApp.gaphor`. Si el usuario amplía la
vista de datos, representar `IntegrantePersonal.id` como clave interna generada,
el documento editable y único por tipo/número, y la relación opcional `usuario_id`
con `User.id`; no representar el documento como FK de cuentas ni alterar el
contenido firmado de Permisos.
Para representar la ampliación, añadir el enum compartido, el coordinador de
correcciones, la auditoría y el recorrido revisar→confirmar→guardar ambos o cancelar.
La confirmación es una decisión de usuario previa a la operación, no una copia
automática ni dos escrituras independientes desde el frontend.
