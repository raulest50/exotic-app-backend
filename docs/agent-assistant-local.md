# AgentAssistant: API de pago y cupo estimado

## Adjuntos en el compositor — 15 de diciembre de 2026

Mejora visual implementada en el frontend, pendiente de despliegue. El botón de
clip junto a Enviar abre el selector XLSX. Arrastrar archivos sobre el compositor
muestra un borde y el mensaje «Suelta tu Excel para adjuntarlo» antes de soltarlos;
la carga comienza al seleccionar o soltar. Se rechazan varios archivos a la vez.
Los arrastres de texto conservan su comportamiento. Los límites y las
validaciones del submódulo Excel siguen aplicándose.

`src/pages/AgentAssistant/excel/AssistantExcelComposer.tsx` encapsula el selector,
los eventos de archivos, el indicador de carga y la ficha con nombre, destino,
Configurar y Quitar. `AssistantExcelSettings`, exportado desde
`AssistantExcelPanel.tsx`, muestra la configuración en un diálogo después de
subir el archivo. El panel conserva únicamente las acciones de exportación
junto al resultado. `AgentAssistant.tsx` aporta el campo de pregunta y Enviar;
`useAssistantExcel.ts` conserva el estado y expone el nombre del archivo en carga.
Los contratos HTTP y el backend ejecutable no cambian; no hay dependencias nuevas.

La historia `AdjuntosEnElCompositor` en `AgentAssistant.stories.tsx` permite
revisar el flujo con respuestas simuladas, sin servidor ni consumo de OpenAI.
Validación: `bun run lint` y `bun run vite build` correctos; persiste la advertencia
previa de tamaño de bundle. La revisión manual local verificó el selector con un
XLSX ficticio, el diálogo, el cambio de destino, las etiquetas accesibles, la ficha,
su retirada y la conservación de la pregunta; la consola no mostró errores ni
advertencias. Ladle no pudo cargar por la incompatibilidad existente de su Vite 6
con el plugin React de Vite 8; se revisó la misma historia con Vite 8 mediante una
entrada temporal, retirada al terminar. No se ejecutaron suites automatizadas.
Quedan pendientes el arrastre de un archivo desde el sistema operativo y el
recorrido real de API upload→consulta→descarga. No se consultaron bases de datos
ni se desplegaron cambios.

Pendiente de sincronización manual con Gaphor: en «AgentAssistant — integración
local», añadir `AssistantExcelComposer.tsx` dentro del submódulo Excel del frontend,
su composición por `AgentAssistant.tsx` y su uso del hook y del diálogo; precisar
que `AssistantExcelPanel.tsx` conserva configuración y exportación, sin el selector
visible inicial. En «AgentAssistant — uso de solo lectura», incorporar clip o
arrastre→carga→configuración→ficha, y situar las descargas junto al resultado.
El arrastre del archivo es independiente del arrastre de la mascota a las esquinas.
No se ha editado `ExoticApp.gaphor`; continúa la deuda previa documentada abajo.

## Maestro de proveedores — 10 de diciembre de 2026

Se añade `asistente_proveedores` al registro único del compilador y del prompt.
Exige nivel máximo del módulo PROVEEDORES >= 1, igual que la consulta actual de
Proveedores; cuentan sus pestañas y MAIN legado. No exige permiso de Productos
ni se concede por Compras/Pagos. Se conservan las revalidaciones de la vista al
proponer, ejecutar y recuperar resultados, la confirmación y el respaldo previo.

La proyección fija contiene una fila por proveedor: identificación comercial,
nombre, tipo de identificación (0 CC / 1 NIT), ciudad, departamento, registro,
condición de pago literal, plazo negociado y límite de recepciones parciales.
Cinco indicadores booleanos permiten filtrar categorías sin ampliar la gramática
a arrays ni duplicar proveedores: servicios operativos, materias primas,
materiales de empaque, servicios administrativos y equipos/otros servicios.
NULL conserva la ausencia de clasificación; una categoría no acredita un vínculo
con un material. El plazo negociado es una referencia en días calendario, no un
KPI real. El límite configurado no indica recepciones restantes de una OCM.

No se exponen pk, contactos, teléfonos, correos, documentos, URLs, observaciones,
pagos ni precios. Se omite régimen tributario porque codificación/entidad y
detalle frontend tienen correspondencias previas contradictorias. Condición de
pago conserva el texto porque existen representaciones históricas distintas.
No hay un estado activo/inactivo en el maestro. No se modifica el módulo original
ni su esquema. Esta ampliación requiere construir y desplegar ambos productos.

Pendiente de sincronización manual con Gaphor: añadir la vista y su permiso a
«AgentAssistant — integración local» y «AgentAssistant — uso de solo lectura»;
retirar la exclusión absoluta de proveedores de sus descripciones. Se mantiene
la deuda previa del modelo sobre integración OAuth y catálogo inicial de dos
vistas. No se ha editado ExoticApp.gaphor.

## Excel implementado como submódulo de IA — 10 de diciembre de 2026

Implementación local, pendiente de despliegue y aceptación funcional. La salvedad
final del usuario se aplica a Excel como submódulo dentro de IA, en backend y
frontend. No se extrae IA a otro servicio ni se reestructura el resto del sistema.
No hay dependencias nuevas ni migraciones. Los apartados de estudio posteriores
se conservan como antecedentes, no como descripción exacta de lo implementado.

### Archivos y fronteras

Backend, bajo `src/main/java/exotic/app/planta/`:

- `service/agentassistant/excel/AssistantExcelTypes.java`: contratos y límites.
- `service/agentassistant/excel/AssistantExcelPort.java`: lectura/escritura de
  libros por una interfaz propia, sin tipos POI.
- `service/agentassistant/excel/AssistantExcelService.java`: adjuntos, selección de
  listas, cola, artefactos, caducidad y cancelación. Núcleo Java sin Spring, JPA,
  JDBC, autenticación ni proveedor de IA.
- `service/agentassistant/excel/adapter/PoiAssistantExcelAdapter.java`: validación
  XLSX y generación SXSSF. Es el único archivo del submódulo que importa POI.
- `service/agentassistant/excel/adapter/AssistantExcelConfiguration.java`: ensamblaje
  Spring y cierre del servicio.
- `resource/agentassistant/excel/AgentAssistantExcelResource.java`: API de archivos.

Frontend, bajo `src/pages/AgentAssistant/excel/`:

- `types.ts`: contratos y cliente abstracto del submódulo.
- `excelApi.ts`: adaptador Axios a la API autenticada existente.
- `useAssistantExcel.ts`: estado, caducidad, solicitudes y seguimiento.
- `AssistantExcelPanel.tsx`: adjuntar, seleccionar criterios y descargar.

AgentAssistantService conserva la autoridad sobre permisos, catálogo, conexión,
respaldo y mantenimiento. Adapta esos controles al núcleo Excel. El compilador
SQL y el repositorio permanecen en IA, no se trasladan a Excel. AgentAssistant.tsx
compone el panel y le proporciona el cliente y el puente de fallos de sesión.

### Uso, límites y permisos

Se admite XLSX de hasta 2 MiB, 5 hojas, 5.000 filas, 50 columnas y 100.000 celdas.
Se rechazan contenido cifrado, macros, vínculos externos, fórmulas y archivos
fuera de presupuesto, incluido su tamaño descomprimido. No se importan filas a BD.
El usuario elige hoja, columna, catálogo y campo; puede indicar que la primera
fila contiene datos en lugar de encabezados. Se conservan códigos como texto,
se omiten vacíos y se deduplican los criterios para ejecutar una coincidencia
exacta. Un nombre puede devolver varios registros; no se elige uno por conjetura.
Esta versión no crea una hoja adicional de conciliación de no encontrados por
fila de origen. La vista previa de la columna permite revisar sus valores.

La IA recibe el destino, campo y número de criterios; no recibe el archivo ni
sus valores. El servidor enlaza los criterios como array JDBC dentro de la vista
autorizada, antes de filtros, agrupaciones y conteos. El mismo plan inmutable se
conserva con la operación; sus valores no se reconstruyen desde texto de la UI.

La vista previa conserva 200 filas. Preparar Excel completo ejecuta otra lectura
con los mismos filtros, respetando cualquier top/límite lógico de la consulta.
El servidor permite hasta 50.000 filas y 25 MiB de salida; superar un presupuesto
no publica un archivo parcial como completo. La lectura usa cursor JDBC y la
escritura SXSSF mantiene una ventana pequeña de filas. La descarga tiene un
timeout propio de 5 minutos en servidor y cliente. El archivo contiene Resultados
y Procedencia, con alcance, versión de catálogo, fechas reales de lectura y
número de filas. Los datos pueden diferir de una vista previa anterior.

Se mantienen la confirmación y el respaldo previo exigidos a una nueva lectura.
El permiso del asistente no concede permisos de módulos ni de exportación. La
descarga y publicación revalidan usuario, JWT vigente, sesión, permiso del módulo
y permiso independiente de exportación. Los controles se revisan también por
bloques durante la generación y transferencia. Una renovación del token exige
preparar los adjuntos de la nueva sesión.

Los adjuntos y exportaciones caducan a los 20 minutos. Hay un máximo de dos
adjuntos por sesión y cuatro en total; una lectura XLSX y una generación de
exportación simultáneas, con cola de dos exportaciones. Los adjuntos se mantienen
en memoria acotada y los artefactos en directorios temporales privados. El barrido
periódico elimina además planes y copias de criterios vencidos; quitar un adjunto
invalida operaciones y exportaciones vinculadas. Cambiar conexión cancela trabajo
de Excel y elimina sus referencias. Los borrados de archivos ocupados se reintentan.
No se persisten conversaciones, listas o archivos Excel en PostgreSQL.

### API y compatibilidad

- GET `/agent-assistant/excel/capabilities`: destinos y campos del usuario.
- POST `/agent-assistant/excel/attachments`: multipart file XLSX.
- DELETE `/agent-assistant/excel/attachments/{id}`: retirar la lista.
- POST `/agent-assistant/excel/operations/{id}/exports`: iniciar/recuperar el trabajo
  de esa operación y sesión, sin duplicarlo por reintentar la solicitud.
- GET `/agent-assistant/excel/exports/{id}`: consultar estado.
- DELETE `/agent-assistant/excel/exports/{id}`: cancelar.
- GET `/agent-assistant/excel/exports/{id}/download`: XLSX autenticado, no-store.

El chat añade el campo opcional `excel` con attachmentId, sheetIndex, columnIndex,
table, field e includeFirstRow. Los clientes sin adjunto conservan el contrato
anterior. Los estados y errores de archivos no se incorporan al historial de la
IA como filas. La suite e2e que inspecciona contratos deberá cubrir estas rutas;
su ejecución no forma parte de esta implementación sin autorización de pruebas.

Validación local de esta implementación: `gradlew.bat build -x test compileTestJava`,
`bun run lint` y `bun run vite build` correctos. Las fuentes de pruebas compilaron,
pero no se ejecutaron pruebas. Vite conserva sus advertencias de tamaño de bundle;
POI avisa de una API deprecada en el adaptador. El diagnóstico global
`bunx tsc --noEmit --project tsconfig.json` se detuvo con TS6305 por
src/utils/appVersion.d.ts sin construir desde appVersion.ts; no acredita una
comprobación global de tipos aprobada. La revisión visual y el recorrido real
upload→consulta→descarga quedaron pendientes: el navegador no pudo abrirse.
No se iniciaron servicios backend, no se consultó una BD ni se consumió OpenAI
para esta validación. No se desplegó la implementación.

Pendiente de sincronización manual con Gaphor: añadir los diez archivos anteriores
y sus puertos/adaptadores a «AgentAssistant — integración local», y los recorridos
de adjunto, selección, búsqueda, vista previa, exportación, cancelación y descarga
a «AgentAssistant — uso de solo lectura». Las fronteras de lectura y autorización
continúan en IA/Exotic; la edición del modelo no se realiza automáticamente.

## Estudio inicial de Excel para el asistente — 10 de diciembre de 2026

**Antecedente de diseño: contrastar con la implementación descrita arriba.**
Alcance aclarado por el usuario: adjuntar listas de códigos, identificaciones o
nombres para buscar en Exotic, y descargar resultados que excedan la vista previa
del chat. El archivo aporta criterios de búsqueda; no importa, crea ni actualiza
registros en PostgreSQL. El análisis libre de libros queda como ampliación futura.
La recomendación de India es procesar y generar los libros en Java, con Apache
POI, y utilizar la IA para interpretar la intención y proponer una búsqueda
estructurada. El usuario pide minimizar dependencias y permitir evolución
independiente del módulo del agente.

### Base existente y decisión

- Backend: `poi-ooxml:5.4.0` en build.gradle.kts; CargaCostosExcelParser ya lee
  libros y OcmPendientesExcelService genera XLSX. El primero está acoplado a un
  formato de carga de costos y no debe reutilizarse como importador genérico.
- Frontend: ExcelJS 4.4 y ECharts ya existen. Para el asistente se recomienda
  mantener en Spring la generación, los permisos y la entrega del archivo.
- ChatRequest y AssistantAiGateway.Turn solo contienen texto; el gateway retorna
  kind/message/sql. QueryResult contiene columnas, filas y truncamiento, sin
  adjuntos ni artefactos. La mejora requiere ampliar esos contratos y la UI.
- Los resultados actuales tienen límites de 200 filas, 16 columnas y 200 kB.
  Esos límites corresponden a la vista previa. Exportarla no produce un informe
  completo; el caso solicitado necesita una ejecución de exportación diferenciada.
  Deben conservarse filtros, fecha de obtención y alcance efectivo del resultado.

### Lista de Excel como entrada de búsqueda

1. Adjuntar XLSX y seleccionar hoja y columna: por ejemplo, «buscar estos códigos
   de producto» o «consultar estos proveedores». Mostrar vista previa, tipo de
   criterio y cantidad de filas útiles, vacías y duplicadas antes de ejecutar.
2. El adaptador de Excel produce una lista tipada, con referencia a la fila de
   origen. Los adjuntos son temporales, aislados por usuario y entorno, y tienen
   identificador opaco, caducidad, cancelación y eliminación. No usar tablas
   temporales de PostgreSQL ni operaciones de importación para alojar la lista.
3. La IA recibe el esquema y el mapeo necesario junto a una referencia al adjunto;
   el backend resuelve los valores. No insertar miles de códigos en el prompt ni
   requerir que OpenAI abra el libro. El modelo no elige usuario, entorno ni permisos.
4. Validar la capacidad de lectura, campo de búsqueda y columnas de salida contra
   el catálogo vigente. Resolver las listas mediante parámetros JDBC (arrays o
   lotes acotados de IN), sin interpolar celdas en SQL ni ejecutar una consulta por
   cada fila. Una lista vacía nunca se interpreta como una búsqueda sin filtro.
5. Preferir coincidencia exacta para códigos e identificaciones; para nombres,
   distinguir coincidencia única, múltiples candidatos y no encontrado. Preservar
   el vínculo con cada fila de entrada aunque la ejecución deduplique criterios.
   La normalización y la búsqueda aproximada deben ser explícitas; no seleccionar
   un candidato ambiguo por conjetura ni corregir identificaciones silenciosamente.

### Descarga de resultados grandes

El chat conserva una vista previa pequeña. «Descargar Excel completo» crea un
trabajo de lectura/exportación con límites propios medidos de filas, bytes,
tiempo y concurrencia. Lee mediante cursor/streaming y genera XLSX con POI/SXSSF
sin materializar todas las filas en memoria ni enviarlas al modelo. La descarga
no puede presentarse como completa si se alcanzó un límite; debe informar el
fallo o exigir filtros adicionales. «Descargar vista previa» sería otra acción,
identificada expresamente como parcial.

Guardar un manifiesto inmutable del plan autorizado: capacidad y versión de
catálogo, proyección, filtros y parámetros, orden, límite lógico solicitado,
adjunto y su huella, propietario y entorno. Distinguir un «top 10» pedido por el
usuario del tope técnico de 200 filas de la vista previa. No reconstruir una
exportación completa borrando LIMIT mediante sustituciones de texto.

La exportación puede ser otra ejecución de la misma búsqueda en un momento
posterior; mostrar esa fecha y no afirmar que reproduce exactamente las filas
de una vista previa anterior. Si se requiere identidad temporal, definir una
instantánea de lectura consistente y su costo antes de implementarla. Conservar
las reglas actuales de confirmación, respaldo y mantenimiento para las lecturas
nuevas; serializar un resultado existente no requiere ejecutar otra consulta.

El trabajo tendrá estados de espera, ejecución, listo, error, cancelación y
caducidad; un reintento de seguimiento no crea otra exportación. Volver a validar
propietario y permisos vigentes al iniciar, publicar y descargar el archivo.
Invalidar adjuntos y resultados ante cambios de sesión/entorno y limpiar todos
los derivados al caducar. Los permisos no quedan congelados por el manifiesto.
El libro incluirá resultados y procedencia; las búsquedas por lista conservarán
la conciliación de encontrados, no encontrados y ambiguos.

### Arquitectura propuesta para evolución independiente

Usar un módulo de funcionalidad cohesivo con núcleo de aplicación Java y puertos
propios, integrado inicialmente en el backend existente. Las dependencias apuntan
hacia el núcleo: los adaptadores implementan sus interfaces, y el núcleo no importa
Spring, JPA, JDBC, Apache POI, clientes OpenAI ni entidades de otros módulos.
Preparar un subproyecto Gradle para el núcleo permite que esa frontera quede
verificada por compilación; el inventario concreto de archivos se propondrá antes
de crear o mover fuentes. El ensamblaje Spring queda en la aplicación anfitriona.

| Frontera | Responsabilidad |
| --- | --- |
| Núcleo del agente | Casos de uso, planes tipados, adjuntos por referencia, trabajos, estados y DTO propios de resultado. |
| Puerto de IA | Interpretar intención y proponer un plan; adaptador del proveedor intercambiable. |
| Puerto de lectura de Exotic | Publicar capacidades autorizadas y ejecutar planes validados; la proyección SQL y la semántica de cada módulo quedan en el adaptador. |
| Puerto de identidad y acceso | Obtener identidad del servidor y revalidar capacidades/permisos actuales; el núcleo no importa User ni ModuloSistema. |
| Puerto de hojas de cálculo | Convertir XLSX a criterios tipados y resultados a XLSX; POI queda dentro del adaptador. |
| Puerto de temporales | Custodiar adjuntos/artefactos por propietario, entorno y vencimiento. |
| Integración anfitriona | Conectar los puertos con seguridad, mantenimiento, respaldo y recursos existentes, conservando las reglas vigentes. |

Los contratos usarán tipos propios del agente, no Entity JPA, ResultSet,
MultipartFile, Workbook ni DTO internos de Compras/Stock. Una capacidad describe
campos, filtros y autorización en un solo registro compartido por planificación
y ejecución; añadir un módulo de negocio no debe acoplar su entidad al núcleo.
No introducir dependencias circulares ni acceso a implementaciones internas.
Estas fronteras corresponden al concepto documentado de módulos con API pública
y detalles internos encapsulados; la elección aquí es un diseño para Exotic y
no una adopción de la dependencia Spring Modulith.
[Módulos e interfaces](https://docs.spring.io/spring-modulith/reference/fundamentals.html),
[restricciones de dependencia](https://docs.spring.io/spring-modulith/reference/verification.html).

En frontend, mantener juntos el chat, adjuntos, vista previa, trabajos y descargas
del agente. Su API pública recibe un cliente HTTP y contexto de sesión mediante
un puente de integración; la UI interna no depende de la implementación del editor
de Usuarios, de páginas de Stock/Proveedores ni de identificadores del proveedor
de IA. Los contratos cliente/servidor deben evolucionar de forma compatible; el
estado de los archivos no se mezcla con el historial textual del modelo.

**Independencia de evolución no equivale a despliegue independiente.** En esta
primera etapa el módulo comparte proceso y release con Exotic, pero su núcleo y
adaptadores pueden cambiarse y verificarse por separado. Si se exige desplegarlo
sin publicar el backend, habrá que extraer un servicio y adaptar los puertos a
contratos remotos de lectura/autorización; esa extracción requiere otra decisión
operativa. Los contratos propuestos facilitan ese paso, sin prometer autonomía
de despliegue por una mera separación de carpetas.

Acoplamientos actuales que la implementación tendrá que reducir:
AgentAssistantService importa User/ModuloSistema, BackupTotalExportService,
DatabaseImportMaintenanceService y QueryRepository.QueryResult; el compilador
importa enums de inventarios. RunningOperation conserva SQL de presentación y
resultado acotado, y execute elimina la propuesta con el plan compilado. No existe
todavía un manifiesto de exportación reutilizable. En frontend,
AuthorizedAgentAssistant y agentAssistantApi dependen directamente del contexto
de sesión y configuración global. Estas observaciones no implican que el código
actual ya tenga las fronteras propuestas.

Secuencia: fijar contratos y desacoplar núcleo/adaptadores; conservar el flujo
actual; añadir búsqueda por listas y vista previa; añadir exportación completa
como trabajo con streaming. Gráficas futuras consumirán los mismos resultados
tipados. El inventario de archivos, la migración del código y sus comprobaciones
de compatibilidad quedan pendientes de una implementación autorizada. Gaphor
requiere actualizar manualmente «AgentAssistant — integración local» con estas
fronteras y «AgentAssistant — uso de solo lectura» con adjunto, búsqueda,
vista previa, trabajo de exportación y descarga. No se modifica el modelo.

### Archivos, límites y datos enviados a la IA

Fijar límites medidos de bytes comprimidos/descomprimidos, hojas, filas, columnas,
celdas, tiempo y concurrencia antes de habilitar el flujo. Los 10 MiB/5.000
candidatos de CargaCostosExcelParser son un antecedente, no una garantía para un
libro genérico. Revisar versiones y dependencias transitivas de POI al implementar.
Para libros grandes, evaluar lectura por eventos y escritura SXSSF; no cargar
todo el libro en memoria por defecto. Los temporales de streaming se eliminan.
Apache documenta consumo potencial alto incluso con archivos comprimidos pequeños.
[Seguridad POI](https://poi.apache.org/security.html),
[lectura/escritura y memoria](https://poi.apache.org/components/spreadsheet/limitations.html).

Rechazar inicialmente libros cifrados y contenido con macros. No ejecutar
fórmulas, enlaces externos ni instrucciones de celdas. Distinguir valores
almacenados de resultados recalculados; no prometer recálculo de Excel. Las
cadenas exportadas se escriben como texto, nunca como fórmulas inferidas.
Las celdas no pueden redefinir identidad, permisos, entorno ni capacidades.

Hoy las filas de BD no se envían al modelo. Antes de ampliar ese recorrido,
mostrar al usuario qué hojas/columnas o resultados se compartirán y para qué.
Enviar solo metadatos, muestras o agregados necesarios con autorización aplicable;
la respuesta debe reconocer ese alcance. No incorporar todo el libro al historial
textual ni publicarlo en una URL. Un resumen calculado localmente puede mostrarse
sin enviar las filas a OpenAI. La eliminación cubre adjunto, derivados y descarga.
Para las listas de búsqueda y las descargas aquí solicitadas, la preparación del
archivo, el cotejo completo y la generación del libro pueden quedarse en Exotic;
compartir el libro con OpenAI no es un requisito de este recorrido.

### Alternativas gestionadas por OpenAI

Responses admite XLSX como input_file, pero su preparación incluye hasta las
primeras 1.000 filas por hoja y no incorpora los gráficos incrustados. No es la
base indicada para garantizar totales sobre libros mayores completos.
[File inputs](https://developers.openai.com/api/docs/guides/file-inputs).

Code Interpreter puede analizar XLSX y generar archivos; requiere administrar
contenedores, descargar sus artefactos y manejar su expiración. Se propone como
fase posterior para análisis libres más complejos. Añade costo de ejecución que
el contador actual de Exotic, basado en tokens, no contempla; deberá ampliarse
la contabilidad antes de habilitarlo. No se activó ni consumió esta herramienta.
[Code Interpreter](https://developers.openai.com/api/docs/guides/tools-code-interpreter),
[precios](https://developers.openai.com/api/docs/pricing).

store=false no sustituye el borrado de archivos/contenedores. Cualquier variante
remota requiere definir carga, retención, expiración y eliminación explícitas,
además de la política de datos de cada recurso.
[Files API](https://developers.openai.com/api/reference/resources/files/methods/create),
[controles de datos](https://developers.openai.com/api/docs/guides/your-data).

### Aceptación pendiente de una implementación futura

Comprobar aislamiento entre usuarios, revocación antes de descargar y caducidad;
listas vacías, duplicadas y con nombres ambiguos; ceros iniciales y precisión de
identificaciones; vista previa limitada frente a exportación completa; conservación
del límite lógico solicitado y del plan; frescura/instantánea declarada; decimales
y fechas; límites y eliminación ante fallos; rechazo de libros no admitidos;
fórmulas sin ejecución y ausencia de escrituras de negocio. En la UI,
distinguir propuesta, ejecución, ausencia de filas y descarga disponible. El
estudio no acredita una corrida de estas verificaciones ni un despliegue. Al
implementar, verificar además el grafo de dependencias y la compatibilidad de los
contratos del módulo, con núcleo libre de imports de adaptadores y del anfitrión.

## Ampliación del catálogo de lectura — 9 de diciembre de 2026

El catálogo ejecutable incluye productos/materiales y estas vistas virtuales del
servidor; no se crean tablas físicas ni se amplían las conexiones del proveedor:

| Vista | Permiso de lectura adicional al asistente |
| --- | --- |
| `asistente_productos`, `asistente_materiales` | PRODUCTOS / CONSULTA_PRODUCTOS, con compatibilidad MAIN |
| `asistente_stock`, `asistente_stock_lotes` | STOCK / CONSOLIDADO |
| `asistente_movimientos` | STOCK / KARDEX |
| `asistente_transacciones` | STOCK / HISTORIAL_TRANSACCIONES_ALMACEN |
| `asistente_ordenes_produccion` | PRODUCCION / HISTORIAL |
| `asistente_ordenes_fabricacion` | PRODUCCION / CREAR_ORDEN_FABRICACION, PROGRAMACION_MPS_OF o APROBACION_MPS_OF |
| `asistente_reportes_produccion` | TRANSACCIONES_ALMACEN / INGRESO_PRODUCTO_TERMINADO |

El nivel mínimo es 1; master/super_master conservan su excepción administrativa.
No se hereda consulta global por ser responsable de un área. El permiso del
asistente por sí solo no concede ninguno de estos permisos de negocio.

El prompt presenta únicamente las vistas autorizadas para el usuario actual.
El compilador valida ese mismo conjunto; la propuesta conserva la vista usada
para volver a autorizar al ejecutar, después de consultar y al recuperar una
operación. La huella del contexto identifica la base estática y el catálogo
completo; la fecha de negocio y el catálogo del usuario se componen por petición.
La referencia de hoy/ayer/mañana procede de AppTime en America/Bogota.

Stock suma cantidades ya firmadas solo cuando afecta_inventario=true. El resumen
incluye productos inventariables sin movimientos con saldo cero; separa saldo
físico y los cuatro almacenes. GENERAL no garantiza consumibilidad: la vista por
lotes expone estado de calidad y vencimiento. Los movimientos conservan consumos
directos sin efecto en inventario y referencias a transacciones OP/OF/OCM.
Las cabeceras de transacciones se cuentan sin duplicarlas por sus líneas.

Los reportes finales por lote de OP distinguen cantidad_reportada,
cantidad_confirmada y estados PENDIENTE/CONFIRMADO/ANULADO. Para producción de un
día se filtra fecha_produccion y se excluyen anulados de los totales activos;
reportado_en y cerrado_en pueden corresponder a otros días. No se incluyen
reportes informativos por etapa. La cantidad planificada OP/OF no se presenta
como producción real. Las cantidades se agrupan por producto/unidad.

Los joins, traducciones de enums y agregaciones son SQL fijo del servidor.
La gramática del modelo sigue admitiendo una única vista, sin joins libres,
subconsultas, escrituras, tablas físicas, usuarios, costos ni documentos.
Los parámetros de texto se enlazan con JDBC Types.OTHER para que PostgreSQL
infiera fecha/timestamp/texto desde la columna, sin interpolar valores en SQL.
Se conservan confirmación, respaldo previo, límites de resultados y tiempos,
contabilidad de uso y resultados fuera del historial enviado a OpenAI.

En Gaphor quedan pendientes las descripciones del catálogo y permisos por vista
en «AgentAssistant — integración local» y «AgentAssistant — uso de solo lectura».
El modelo no se modifica automáticamente. Los apartados siguientes conservan
el contexto histórico de las versiones iniciales.

Implementación del 18 de noviembre de 2026. La comunicación usa Responses API
desde Spring mediante `OpenAiAssistantGateway`, que implementa
`AssistantAiGateway`. No utiliza suscripciones, OAuth, login de Codex ni un
servidor intermediario. El frontend no configura cuentas ni recibe la API key.

## Configuración privada del backend

Configurar estas variables en la ejecución de Spring (IDE, proceso o secretos
del servicio remoto). No son variables `VITE_*` y no van en el frontend:

| Variable | Configuración |
| --- | --- |
| `OPENAI_API_KEY` | Clave privada del proyecto de OpenAI. |
| `ASSISTANT_ENABLED` | `true` para habilitar el proveedor; predeterminado `false`. |
| `ASSISTANT_BUDGET_USD` | Importe asignado a este cupo de Exotic; por ejemplo `20`. Predeterminado `0`, que impide peticiones pagadas. |
| `ASSISTANT_QUOTA_ID` | Referente estable, predeterminado `exotic-initial`. Mantenerlo al reiniciar o desplegar. |

No pegar la clave en chats, comandos, código, configuraciones compartidas del IDE
ni capturas. Los archivos `application*.properties` locales permanecen privados
y no se han leído ni modificado en esta implementación.
Los parámetros de la integración retirada `app.agent-assistant.enabled` y
`app.agent-assistant.model` no activan esta API. La nueva configuración interna
usa `app.agent-assistant.api.*`, para no reutilizar por accidente ajustes previos.

Para la ejecución local se admite además `.local/agent-assistant.properties`,
importado opcionalmente desde el directorio de trabajo del backend. Está fuera
del classpath y del artefacto compilado; `/.local/` y `*.properties` se excluyen de
Git. Este archivo se preparó en este PC con permisos NTFS explícitos para la
cuenta que ejecuta Java y SYSTEM. No se transfirió la propiedad del archivo.
No copiarlo al repositorio de despliegue ni incluirlo en imágenes.
Al ejecutar desde IntelliJ, conservar el directorio de trabajo en la raíz del
backend. Los entornos remotos continúan usando variables y secretos del servidor.

Modelo predeterminado: `gpt-5.4-mini-2026-03-17`. Tarifas Standard verificadas el
18/11/2026: entrada 0.75, entrada cacheada 0.075 y salida 4.50 USD por millón.
Si el operador cambia `ASSISTANT_MODEL`, debe elegir un modelo compatible con
Responses, Structured Outputs y `reasoning.effort=none`, y actualizar también
`ASSISTANT_INPUT_USD_PER_MILLION`, `ASSISTANT_CACHED_INPUT_USD_PER_MILLION` y
`ASSISTANT_OUTPUT_USD_PER_MILLION` según el modelo y modalidad contratados.
No se solicitan herramientas, caché de retención extendida ni niveles Fast.

Referencias: [modelo y tarifas](https://developers.openai.com/api/docs/models/gpt-5.4-mini),
[Responses](https://developers.openai.com/api/docs/guides/text),
[salida estructurada](https://developers.openai.com/api/docs/guides/structured-outputs).

## Uso y alcance

Con las variables configuradas y Flyway aplicado al arrancar Spring:

1. Entrar a Exotic con acceso vigente al asistente y consulta de Productos.
2. Abrir el panel y escribir `hola`. La respuesta se obtiene del proveedor real;
   no existe un saludo artificial ni fallback simulado.
3. Preguntar por productos o materiales. La IA propone una lectura del catálogo
   permitido, que el backend compila y valida.
4. Pulsar **Consultar información**. Se exige el permiso independiente de
   respaldo; se comprueba el archivo previo antes de ejecutar la lectura.
5. El resultado se muestra en tabla. El SQL no se representa visualmente; sigue
   formando parte del contrato técnico de propuestas y operaciones.

Se conservan límites de historial, aislamiento de propuestas por usuario,
revalidación de permisos, transacción PostgreSQL de solo lectura, consultas
parametrizadas y límites de resultados. No se permiten escrituras. Los resultados
no se envían a OpenAI. El proveedor recibe pregunta, historial textual y catálogo
permitido, con `store=false`, salida estructurada, máximo 1600 tokens de salida
y sin herramientas. No hay reintentos automáticos de peticiones pagadas.

El estado comprueba configuración y cupo, sin hacer una llamada pagada de sondeo.
La validez de la clave, acceso al modelo y disponibilidad de OpenAI se comprueban
al enviar la primera pregunta; los errores del proveedor se sanean.

## Contexto de Exotic versionado

La parametrización inicial del 19 de noviembre de 2026 incorpora
`AgentAssistantContext`. Al crear el componente carga una vez, en UTF-8 estricto,
los recursos `agentassistant/exotic-domain-context.md` y
`agentassistant/exotic-relational-model.md`. Los archivos se versionan junto al
backend; para aplicar cambios se recompila y se reinicia o recarga Spring.
No se configuran en el navegador ni en el panel de claves de OpenAI.

El primer recurso describe el ámbito exclusivo de Exotic y distingue terminados,
OP, OF, lotes, proveedores, unidades y existencias. El segundo es un inventario
estático saneado de las fuentes de negocio, no una introspección de la base
desplegada. No contiene registros reales ni lee archivos de configuración privada.
Los nombres físicos solo se presentan cuando están comprobados; las referencias
lógicas no deben convertirse en nombres SQL por conjetura.

La revisión inicial clasifica las 146 entidades JPA de 17 dominios: publica
135 entidades y 299 relaciones de negocio; excluye 11 entidades y 200 campos o
relaciones sensibles. La exclusión comprende identidades de autenticación,
controles secretos, datos personales sensibles, binarios y contenido opaco de
auditoría. El contexto contiene estructura, nunca valores de esos registros.

El contexto se añade a cada petición del proveedor, junto al historial acotado
del usuario y al catálogo ejecutable real. El tamaño se limita a 32 KiB para el
documento de dominio y 256 KiB para el modelo; un recurso ausente, vacío, excesivo
o con UTF-8 inválido impide crear el componente. La huella SHA-256 de
`AgentAssistantContext.version()` identifica las instrucciones efectivas sin
registrar su contenido, preguntas, respuestas ni credenciales.

Las preguntas ajenas a Exotic pueden clasificarse como `out_of_scope`; el
servidor devuelve una respuesta fija y no crea propuestas. Las explicaciones de
procesos no se confunden por una palabra aislada con una orden de escritura.
La clasificación del modelo puede equivocarse: los permisos y la gramática de
lectura siguen siendo las barreras de ejecución.

**Conocimiento no equivale a capacidad ejecutable.** Esta primera parametrización
permite explicar conceptos del modelo, pero conserva la consulta autenticada
del catálogo de productos/materiales, confirmación y respaldo existentes.
Todavía no habilita búsquedas de registros de OP/lotes ni escrituras de proveedores.
Esas capacidades requieren sus adaptadores y autorizaciones de negocio; no se
activan adjuntando documentación. Los resultados de consultas continúan fuera
del historial enviado al modelo. Toda pregunta conserva, por ahora, los controles
vigentes de acceso al asistente y consulta de Productos.

El inventario debe revisarse cuando cambien entidades, relaciones o migraciones.
No incorporar automáticamente nuevas tablas o campos al prompt, ni copiar el
repositorio, `AGENTS.md`, archivos privados o respaldos como contexto.
Enviar este conocimiento en cada petición aumenta los tokens de entrada; la
barra de consumo sigue contabilizando el uso informado por el proveedor.

Validación local de esta versión: `gradlew.bat build -x test compileTestJava`
con Java 21 terminó correctamente. Se comprobó que ambos recursos están en el
JAR y que `git diff --check` no informa errores. Las pruebas aisladas quedaron
preparadas, sin ejecutarse por estar pendiente la autorización. No se hicieron
llamadas a OpenAI, consultas de base de datos ni despliegues para esta validación.

## Barra de porcentaje

`AssistantUsageService` estima el consumo a partir de los tokens de entrada,
entrada cacheada y salida informados en cada respuesta. Aplica las tarifas
privadas del servidor y calcula el porcentaje restante respecto al presupuesto
asignado. El frontend recibe solo `usage.configured` y `usage.remainingPercent`;
no recibe importes, tarifas, contadores ni credenciales. Actualiza el estado al
abrir o recuperar foco y después de cada petición. El cupo es compartido entre
los usuarios del mismo backend y referente, no es una bolsa individual.

`AgentAssistantUsageRepository` guarda identificador de respuesta, referente,
modelo, tokens, costo estimado y fecha; nunca prompts, SQL, resultados o usuarios.
La PK evita contar dos veces la misma respuesta. Se registra antes de interpretar
el contenido, también si el modelo rechaza la petición o la respuesta es
incompleta. Los registros sobreviven reinicios y despliegues mientras se conserve
la base de datos. Si no puede registrarse el consumo, se suspenden nuevas
generaciones en ese proceso para no seguir gastando sin contabilidad.

La barra muestra **Cupo estimado restante**, con dos decimales. No representa el
saldo exacto de OpenAI: no incluye otros proyectos, aplicaciones o consumos que
no alcanzaran a registrarse por una caída, error de red o de base de datos.
Tampoco incorpora automáticamente recargas, impuestos, vencimiento de créditos o
cambios de tarifa. Es una referencia de Exotic, no un límite de facturación
garantizado; la última solicitud puede sobrepasar el remanente. Usar los controles
de gasto de OpenAI para límites efectivos del proveedor.

Una recarga acumulativa se refleja aumentando el presupuesto del mismo referente;
así se conserva lo ya gastado. Solo cambiar `ASSISTANT_QUOTA_ID` cuando el operador
decida iniciar un nuevo referente con una asignación explícita. Si entornos
distintos comparten la cuenta OpenAI y bases distintas, asignar a cada uno una
parte del presupuesto: sus contadores no se sincronizan entre bases.

## Persistencia y contrato

Migraciones aditivas idénticas: `db/migration/V128__add_agent_assistant_usage.sql`
y `db/migration-v1/V005__add_agent_assistant_usage.sql`. Cada perfil usa su línea;
no se modifican perfiles, migraciones anteriores, historial ni checksums.
La implementación no ha ejecutado estas migraciones contra una base de datos.

Rutas autenticadas bajo `/agent-assistant`, todas con `Cache-Control: no-store`:
`GET /access`, `GET /status`, `POST /chat`, `POST /proposals/{id}/execute` y
`GET /operations/{id}`. Solo se amplía `/status` con el objeto `usage`.
Actualizar los consumidores contractuales de `exotic-app-e2e` si requieren
comparaciones exactas del estado o de los textos anteriores.

## Validación realizada

- `gradlew.bat build -x test compileTestJava`: correcto con Java 21.
- Pruebas autorizadas: `OpenAiAssistantGatewayTest`, `AssistantUsageServiceTest`
  y `AgentAssistantServiceTest`: 28 pruebas, sin fallos. No usan red, BD ni saldo.
- Frontend: `bun run vite build` correcto; lint focalizado del asistente correcto.
- `bun run lint` global falla en `DispensacionV2Step3SeleccionOrdenes.tsx:65`
  (`react-hooks/exhaustive-deps`), ajeno a estos cambios; no se añadieron supresiones.
- Diagnóstico `bunx tsc --noEmit --project tsconfig.json`: fallos en otros módulos;
  no reporta errores en `src/pages/AgentAssistant/`.
- Ladle falla por incompatibilidad de herramientas (`Missing field moduleType`).
  Revisión visual del componente realizada con Vite y un entrypoint temporal.

Activación local completada: clave guardada directamente desde la ventana oficial,
archivo excluido de Git, compilación correcta y recarga mediante el DevTools ya
presente en IntelliJ. La comprobación de solo lectura del JMX local existente
confirmó `app.agent-assistant.api.enabled=true`, cupo asignado y `Ready=true`.
El proceso conserva Flyway y Hibernate; no se modificó su configuración.
No fue necesario crear un proceso Spring adicional ni cambiar la ejecución de IDE.

El usuario confirmó posteriormente un saludo real con OpenAI. Esa comprobación
no acredita el recorrido de respaldo y lectura ni evalúa esta nueva parametrización.
La revisión automática rechazó transferir la
propiedad del archivo privado por incertidumbre sobre la identidad; se acreditó
la cuenta real del proceso y se resolvió con permisos, conservando la propiedad.

## Gaphor: sincronización manual pendiente

En **AgentAssistant — integración local**, sustituir el gateway OAuth retirado
por `AssistantAiGateway` + `OpenAiAssistantGateway`; retirar el flujo de conexión
de cuentas y representar Responses API desde Spring. Añadir
`AssistantUsageService` y `repo/agentassistant/AgentAssistantUsageRepository.java`,
con dependencia a la tabla `agent_assistant_usage`, y los dos artefactos de
migración. Actualizar el estado de la integración y configuración por servidor.

En **AgentAssistant — uso de solo lectura**, conservar confirmación y respaldo;
actualizar la interfaz para no mostrar SQL y añadir el porcentaje estimado.
No se modificó `ExoticApp.gaphor`; la sincronización sigue pendiente.

La parametrización añade además el componente `AgentAssistantContext`, sus dos
recursos Markdown y la dependencia del servicio hacia el contexto. Representar
por separado el conocimiento del modelo de negocio y el catálogo ejecutable
restringido; actualizar el flujo con la respuesta de fuera de alcance. No dibujar
escrituras de proveedores ni consultas amplias como capacidades ya habilitadas.
