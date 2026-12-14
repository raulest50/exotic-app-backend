# Registro de ingresos, salidas y firma opcional de salida

El formulario público `/visitantes-registro` pertenece a Gestión Humana. Requiere
tipo de ingreso, área/persona a visitar y autorización de datos; cargo/empresa es
opcional. El autorregistro es para mayores de edad. Los ingresos de menores deben
gestionarse en recepción mediante un procedimiento representado, fuera de este flujo.
La captura de firma se realiza únicamente al confirmar la salida en recepción.
Los ingresos nuevos no admiten `autorizaFirma=true` ni una imagen no vacía:
devuelven 400 con «La firma se registra al confirmar la salida». Omitir los campos
anteriores o enviar autorización falsa/nula sin imagen mantiene la compatibilidad.
Las imágenes y evidencias de ingreso ya guardadas se conservan sin reinterpretarlas.

## Configuración desde Administración global

La pestaña **Registro de visitantes** permite mantener el responsable, el correo
o dirección de contacto, el teléfono y la política de tratamiento como texto.
No requiere adjuntos ni una página externa. La nueva pestaña se puede asignar al
responsable de Gestión Humana desde Usuarios: `ADMINISTRACION_GLOBAL` /
`REGISTRO_VISITANTES`, nivel 1 para consultar y nivel 2 para guardar. Se mantienen
las excepciones Master y Super Master del módulo; el permiso de Control de
visitantes no concede por sí solo acceso a esta configuración.

`GET /api/visitantes/configuracion` devuelve la configuración administrativa y
`PUT` guarda una revisión con su versión, fecha y usuario. Un guardado sobre una
versión anterior devuelve 409 y exige recargar; no sobrescribe los cambios de
otra persona. Ambas operaciones requieren autenticación y el nivel correspondiente.

`db/migration/V138__configuracion_privacidad_visitantes.sql`, en la línea
histórica, y `db/migration-v1-202612/V003__configuracion_privacidad_visitantes.sql`,
en la línea consolidada `schema-v1-202612`, crean la misma configuración única,
deshabilitada, con una política base editable y contactos vacíos. Son incrementos
equivalentes revisados para ubicaciones Flyway excluyentes; cada base ejecuta
únicamente el de su línea. Es posible guardar un borrador; para habilitar el registro
público deben completarse responsable, contacto, teléfono y política. El texto
base debe revisarse para ajustarlo a las prácticas de la empresa. No se inventan
teléfonos ni correos, ni se conceden accesos automáticamente.

Los cambios guardados se consultan desde base de datos en cada aviso y registro;
no requieren reiniciar Spring. La política se muestra como texto plano, con sus
saltos de línea, y se incluye completa en la evidencia aceptada por cada visita.
La versión de consentimiento depende del contenido efectivo del aviso y de la
política. Si cambia después de abrir el formulario, el envío exige revisar el
aviso vigente antes de continuar. Los registros anteriores conservan su evidencia.

Por compatibilidad, antes del primer guardado administrativo se conservan las
variables anteriores `VISITANTES_POLITICA_DATOS_URL`, `VISITANTES_CONTACTO_DATOS`
y `VISITANTES_TELEFONO_DATOS`, cuando forman una configuración válida. Después del
primer guardado manda la configuración de base de datos, incluso si se deshabilita;
las variables no vuelven a habilitarla. El aviso público no expone borradores ni
metadatos administrativos. Sin configuración habilitada responde
`disponible=false`; el POST devuelve 503 sin insertar registros.

Aplicar V138 en la línea histórica o V003 después de V002 en la consolidada, y
desplegar los cambios coordinadamente mediante el procedimiento autorizado.
No activar ambas ubicaciones ni editar la raíz consolidada para añadir esta tabla.
Hibernate permanece en `validate`: el backend requiere `visitantes_configuracion`
también cuando el registro público está deshabilitado. La admisión de deployment
debe acreditar la migración de la línea seleccionada antes de activar la imagen.
El nuevo campo público `politicaTexto` amplía la respuesta de
`GET /api/public/visitantes/aviso`; no cambia los campos del POST. La suite
contractual E2E consume estos contratos y no se ha ejecutado en esta iteración.

## Firma y evidencia

La firma de salida es una imagen opcional, con autorización específica previa e
independiente del consentimiento general de ingreso. Puede cerrarse la visita sin
firma. No autentica la
identidad y no se presenta como firma digital certificada.

El servidor guarda el texto exacto y la versión aceptados, la fecha del servidor,
y, cuando se autoriza firma de salida, el PNG normalizado con su SHA-256, el texto
y la versión de esa autorización y el instante de aceptación. Esta evidencia se
almacena en columnas `firma_salida_*`, separadas de la evidencia de ingreso.
El instante de aceptación coincide con `salidaRegistradaEn`, no con la salida
informada, que puede ser anterior. El hash detecta cambios de contenido; no acredita quién firmó. No se
guardan presión, velocidad, trazos, IP ni huellas del dispositivo. Históricos
permanecen sin evidencia nueva: no se atribuye consentimiento retroactivo.

El PNG se valida a 900×300 píxeles y máximo 128 KiB, se decodifica con dimensiones
comprobadas previamente y se recodifica sin metadatos. El JSON público y el PATCH
de salida admiten máximo 192 KiB, incluso sin Content-Length. La cuota de 120
solicitudes por minuto corresponde solo al POST público, no al PATCH autenticado.
El listado usa selección explícita sin binarios ni textos completos de consentimiento.
La imagen de salida se obtiene en
`GET /gestion-humana/visitantes/{id}/firma-salida`, con nivel 1 de
`PERSONAL_PLANTA/CONTROL_VISITANTES`, sin caché. El endpoint anterior
`GET /gestion-humana/visitantes/{id}/firma` conserva exclusivamente las imágenes
históricas de ingreso; `firmaRegistrada` mantiene ese significado y el resumen
añade `firmaSalidaRegistrada` para la imagen del cierre.

`GET /gestion-humana/visitantes/aviso-salida` requiere nivel 2 y devuelve
`{version, autorizacionFirma}`. Su versión depende del texto específico de salida;
el servidor comprueba la versión enviada y conserva su propio texto. Esta consulta
y el cierre funcionan independientemente de que el autorregistro público esté
habilitado. No reciben textos de autorización elegidos por el cliente.

El aviso público se consulta sin credenciales en `GET /api/public/visitantes/aviso`.
El POST exige aceptación booleana y la versión del aviso mostrado; sus textos se
fijan en servidor. Los campos de autorización de datos amplían el contrato del POST.
Desplegar frontend y backend coordinadamente; los consumidores antiguos no envían
los nuevos campos obligatorios. No se ejecutó la suite contractual E2E.

## Fundamento consultado el 23 de noviembre de 2026

La investigación de Manda recomienda una captura gráfica opcional y autorización
específica. No constituye una certificación de identidad o de cumplimiento integral.

- [Ley 1581 de 2012, arts. 8, 9 y 12](https://jurinfo.jep.gov.co/normograma/compilacion/docs/ley_1581_2012.htm): derechos, autorización previa e información del responsable.
- [Decreto 1074 de 2015, cap. 25](https://cancilleria.gov.co/sites/default/files/Normograma/docs/decreto_1074_2015_pr025.htm): autorización de sensibles, evidencia, menores, aviso y política.
- [Ley 527 de 1999, art. 7](https://normograma.dian.gov.co/dian/compilacion/docs/ley_0527_1999.htm): identificación, aprobación y confiabilidad del mecanismo. La imagen pública autodeclarada no las demuestra por sí sola.

## Independencia de módulos

`GestionHumana/Firma/FirmaCanvas.tsx`, `firmaCanvasUtils.ts` y `firma.types.ts` son
copias locales de la captura de Usuarios. Tanto Visitantes como Permisos importan
la copia de Gestión Humana. No cambian los componentes, las firmas persistidas ni
las API de Usuarios. El servicio de firma de visitantes también es independiente.

El modelo Gaphor no contiene un diagrama aplicable a esta funcionalidad. No se edita.

## Salida y trazabilidad

V136 amplía la visita existente. Clasifica los registros previos como
`SIN_SEGUIMIENTO` (sin salida inferida) y crea los nuevos como `PENDIENTE_SALIDA`.
No existe reapertura ni edición del cierre en esta versión.

`PATCH /gestion-humana/visitantes/{id}/salida` conserva el cuerpo sin firma
`{"fechaSalida":"2026-11-25T13:00:00-05:00"}`. Para aportar una firma se añaden
`autorizaFirmaSalida: true`, `firmaSalidaBase64` y `firmaSalidaVersion`. La imagen
es base64 de PNG sin prefijo data URL. Se rechazan campos desconocidos y tipos
incorrectos; una imagen exige autorización verdadera y versión vigente, y una
autorización verdadera exige imagen válida. La fecha debe incluir offset.
El servidor verifica `fechaRegistro <= fechaSalida <= salidaRegistradaEn`;
obtiene `salidaRegistradaEn` de su reloj sin truncarlo y guarda instantáneas
del ID y username del usuario autenticado. Permite fechas anteriores cuando
son posteriores al ingreso. La consulta exige nivel 1 y el cierre nivel 2 de
`PERSONAL_PLANTA/CONTROL_VISITANTES`, con las excepciones administrativas vigentes.

La actualización condicional a pendiente es atómica e incluye la firma de salida
y su autorización en el mismo UPDATE que las fechas y el operador. Un reintento
de una visita cerrada devuelve el primer cierre guardado antes de revalidar la
fecha o firma, sin sustituirlas ni reemplazar al operador. Responde 404 si no existe
la visita, 409 si es un histórico sin seguimiento y 400 por fecha inválida.
Las restricciones SQL exigen metadatos completos para `SALIO`, coherencia entre
fechas y ausencia de metadatos de salida en los otros estados. El operador se
conserva como instantánea, sin FK a una cuenta que podría cambiar o eliminarse.
Las nuevas V140 histórica y V004 consolidada añaden exclusivamente las cinco
columnas de firma de salida. Su CHECK exige todos los metadatos de firma o su
ausencia completa, `SALIO` cuando hay imagen y aceptación igual al instante del
cierre. No modifican firmas, autorizaciones ni cierres anteriores. Cada base
ejecuta únicamente el incremento de su línea Flyway; estas migraciones requieren
aplicación y admisión por el procedimiento de despliegue autorizado.

El listado incluye estado, salida informada, registro del cierre y operador,
sin cargar la firma ni los textos de autorización. Ordena antes de paginar:
pendientes, salieron e históricos; dentro de cada grupo, ingreso e ID ascendentes.
Ya no admite orden configurable. Fecha, rango de horas y nombre filtran todo el
conjunto por **ingreso**: una pendiente de ayer requiere consultar ayer.

La interfaz captura fecha y hora de Colombia y muestra la demora como diferencia
entre el registro del cierre y la salida informada; no se persiste otro indicador.
Si el operador conserva los valores iniciales, el envío retiene los milisegundos
del instante inicial. Si los edita, se envía la hora indicada con offset -05:00,
independientemente de la zona del dispositivo. Tras cerrar, se vuelve a consultar
la página actual con sus filtros.

Aplicar V136 y desplegar ambos componentes coordinadamente mediante el
procedimiento autorizado. La suite contractual de `exotic-app-e2e` consume los
tipos/adaptadores: requiere revisar el nuevo resumen y la retirada del parámetro
`orden`; no se ejecutaron suites automatizadas. No se aplicó la migración ni se
verificaron cierres concurrentes en PostgreSQL durante este cambio.

### Verificación local del 25 de noviembre de 2026

- `bun run lint`: correcto.
- `bun run vite build`: correcto; mantiene el aviso de tamaño de chunks.
- `.\gradlew.bat build -x test` con Java 21: correcto, sin ejecutar pruebas.
- `bunx tsc --noEmit --project tsconfig.json`: conserva diagnósticos ajenos a
  Gestión Humana; no informó errores en los archivos de esta funcionalidad.
- Revisión manual en navegador con los componentes reales y API simulada:
  permiso visual nivel 1/2, salida inmediata, doble clic con una sola solicitud,
  rechazo de salida futura/anterior al ingreso, salida del día anterior,
  demora de 3 h 30 min, estados, filtro por nombre y cambio de página. Consola
  sin errores. Se retiraron la página y sesión ficticias y se detuvo Vite.
- La migración, los permisos efectivos de API y la concurrencia requieren
  validación ejecutada en PostgreSQL. La revisión estática de Datos y Seguridad
  fue favorable y no sustituye esa evidencia.

No se encontró un diagrama aplicable en el modelo Gaphor local; no se requieren
ajustes al alcance actualmente modelado.

### Verificación local de la configuración administrativa (3 de diciembre de 2026)

- `.\gradlew.bat build -x test` con Java 21: correcto.
- `bun run lint`: correcto.
- `bun run vite build`: correcto; conserva el aviso de tamaño de chunks.
- Revisión independiente de contratos, permisos exactos, concurrencia,
  conservación del consentimiento y representación de texto plano. Se corrigió
  la validación de espacios Unicode y se alinearon los límites por puntos de
  código entre frontend, backend y PostgreSQL.
- Revisión manual de los componentes reales con API local simulada en memoria:
  campos obligatorios al habilitar, guardado, consulta sin edición, conflicto
  409 con conservación del borrador, recarga explícita, política visible,
  firma opcional, rechazo de aviso anterior, nueva autorización sin perder
  datos del visitante y fallo de consulta que mantiene bloqueado el envío.
  La consola no informó errores. No se enviaron datos a servicios reales.
- La previsualización temporal se retiró y su servidor se detuvo.

No se ejecutaron suites automatizadas ni se aplicó V138 a una base de datos.
Las comprobaciones con API simulada acreditan la interfaz; no sustituyen la
validación ejecutada de Flyway/JPA, permisos HTTP o concurrencia en PostgreSQL.
No se publicó esta iteración en staging ni se modificó Gaphor.

### Firma al confirmar la salida (14 de diciembre de 2026)

La captura se traslada al cierre: los ingresos nuevos rechazan imágenes, mientras
las firmas de ingreso existentes siguen consultables por su endpoint anterior.
El cierre conserva compatibilidad con solicitudes sin firma y añade evidencia
de salida independiente, autorización versionada y consulta autenticada.

- `.\gradlew.bat build -x test` con Java 21: correcto, sin ejecutar pruebas.
- `.\gradlew.bat compileTestJava` con Java 21: correcto, sin ejecutar pruebas.
- `bun run lint` y `bun run vite build`: correctos; Vite conserva el aviso de
  tamaño de chunks. Se mantiene intacto el canvas compartido con Permisos.
- `git diff --check`: correcto.
- V140 y V004 contienen el mismo SQL; no se modificaron migraciones anteriores.
- Revisión estática independiente del contrato, permisos, preservación de
  históricos, cierre atómico, reintentos y restricciones SQL: sin bloqueantes.
- Revisión en navegador de los componentes reales con API local simulada y
  datos ficticios: ingreso sin firma, cierre con y sin firma, autorización,
  dibujo y limpieza, cancelación sin envío, bloqueo de doble clic, conservación
  de fecha y dibujo tras error y reintento, cierre sin firma cuando falla el
  aviso, consulta diferenciada de imágenes históricas y de salida, controles
  visuales por nivel y adaptación a 390 px. Sin errores de ejecución del navegador.
- Se comprobó la actualización explícita de autorización tras un 400: conserva
  fecha/hora, informa y borra el dibujo y la aceptación anteriores y exige
  aceptar el aviso nuevo antes de volver a firmar.
- Los dos fixtures de integración con escaneo JPA completo incluyen V140;
  el de MPS también incorpora sus prerrequisitos V138/V139 antes ausentes.
  No se cambiaron aserciones ni se ejecutaron las suites.

No se aplicaron migraciones ni se inició Spring; tampoco se efectuaron
despliegues. La vista local simulada y sus archivos temporales se retiraron tras la revisión. El
ensayo de Flyway/Hibernate, los permisos HTTP y los cierres concurrentes en
PostgreSQL siguen pendientes de una verificación autorizada. La compilación y
la revisión con API simulada no sustituyen esa evidencia. No se modificó Gaphor;
el modelo local no contiene un diagrama específico de visitantes aplicable.
