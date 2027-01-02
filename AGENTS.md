# AGENTS.md — DiaLink

## 1. Contexto y alcance

DiaLink es un proyecto universitario de 6 ECTS realizado por Javier y Miguel. Las 150 horas por integrante (300 en total) son una referencia académica orientativa y no limitan el tiempo de desarrollo. El presupuesto estimado de la memoria es de 8.767,50 €. Es una aplicación Android para el seguimiento y la gestión de la diálisis peritoneal domiciliaria en el contexto del PAI de Enfermedad Renal Crónica Avanzada (ERCA), SAS y marco MADEJA. Es un prototipo académico, no una plataforma oficial ni validada para uso clínico real.

La memoria ya incluye introducción, estudio previo (planificación, Gantt, presupuesto y riesgos), análisis (IRQ, FRQ, NFR, casos de uso y trazabilidad) y diseño (Moqups y competencia). La fase actual es la implementación. Priorizar el MVP y evitar sobreingeniería. No inventar requisitos clínicos ni identificadores de requisitos; consultar la documentación si está disponible y señalar discrepancias.

`MEMORIA_APP_GSTI.pdf` (Descargas) es la memoria preliminar anterior a la implementación. Usarla como referencia funcional y clínica, incluidos el análisis, los requisitos, el proceso BPMN y los prototipos de Moqups. La memoria final acompañará a la aplicación en enero y reflejará lo desarrollado. Si hay contradicciones, prevalecen los criterios de la profesora y las decisiones vigentes acordadas por Javier y Miguel. Señalar las discrepancias que requieran su aprobación antes de cambiar el comportamiento.

`G2.pdf` (Descargas) recoge el último prototipo de Moqups antes de la implementación. Ambos PDF son referencias conceptuales sujetas a estas instrucciones. Conservar la identidad de DiaLink, Material 3 y la accesibilidad. No copiar los colores, logotipos, credenciales, selector de rol ni valores clínicos de los prototipos antiguos.

DiaLink es una única aplicación Android con identidad visual propia y los tres perfiles indicados abajo. Bonita BPM sirve de referencia del proceso asistencial. No se presupone integración técnica con Bonita ni existe integración real con los sistemas del SAS. Usar exclusivamente datos ficticios.

### Decisiones de seguimiento del 14/12/2026

Estos acuerdos prevalecen sobre la memoria preliminar y Moqups. Son decisiones para próximas tareas y su inclusión aquí no implica que estén implementadas.

- Al guardar correctamente las constantes, abrir automáticamente el registro de líquidos pasando el `dailyRecordId` correspondiente. Mantener también el acceso independiente al registro de líquidos.
- Al guardar correctamente un intercambio, volver al menú principal del paciente y mostrar una confirmación. Si falla cualquiera de los dos guardados, conservar los datos en el formulario y permanecer en él.
- Miguel se encargará de la navegación del paciente, el historial y las mejoras de accesibilidad, con especial atención a los tamaños de letra. Incorporar imágenes útiles, sobre todo en guías y recursos educativos.
- El nefrólogo podrá dar de alta al paciente y asignarle un enfermero. El paciente seguirá activando su cuenta con DNI/NIE, código y contraseña. El código será de un solo uso, tendrá una validez inicial de 48 horas y podrá regenerarse.
- Tras el alta, mostrar una pantalla con el código, un botón para copiarlo y, si resulta técnicamente viable, otro para enviarlo por correo electrónico.
- Será obligatoria una pantalla de registro para médicos y enfermeros mediante códigos individuales proporcionados por el hospital y vinculados a un rol autorizado. No usar códigos compartidos permanentes ni permitir elegir el rol.
- Incorporar la verificación de correo electrónico o teléfono y estudiar la autenticación en dos factores.
- No contratar servicios de pago ni activar Blaze sin autorización expresa.

### M-02 · Registro e historial del paciente (29/12/2026)

- En constantes, el paciente confirma expresamente el día y la hora de la medición en horario de Madrid. Los campos comienzan vacíos. `recordedAt` identifica la medición y `createdAt` sigue siendo la marca del servidor. Se admiten fechas anteriores. El ViewModel y las reglas locales rechazan mediciones futuras. La regla local compara con `request.time` y no se ha desplegado.
- Al guardar constantes, se conserva la navegación a líquidos con el `dailyRecordId` recién confirmado. Desde Inicio se elige primero el día de Madrid y después la medición de ese día, incluso si solo hay una. Cambiar de día borra la selección. El inicio y el fin del intercambio requieren fechas y horas independientes, admitiendo el paso por medianoche.
- En la interfaz del paciente se muestra «Estado del orificio» con Bien, Regular o Mal. Firestore conserva `GOOD`, `MEDIUM` y `BAD`. En caso de error de carga del historial se ofrece únicamente «Reintentar».
- Las cuatro etiquetas de navegación deben permanecer visibles, en dos filas cuando falte ancho. Los límites verticales de las gráficas se redondean hacia fuera y coinciden con la escala dibujada. Los valores registrados se conservan.
- El nombre visible es DiaLinkApp. El launcher usa una gota con un trazo de seguimiento, recursos vectoriales para API 24–25 y adaptativos desde API 26. Mantener el identificador de aplicación y la configuración de Firebase.

## 2. Tecnología y estructura existente

- Kotlin, Jetpack Compose, Material 3, Android Studio, Navigation Compose, ViewModel y Firebase Authentication / Cloud Firestore.
- Paquete base: `com.example.dialinkapp`. Mantener la estructura existente y comprobar las firmas reales antes de editar.
- Usar las versiones, catálogo Gradle y dependencias ya presentes; justificar cualquier nueva dependencia. No actualizar versiones o cambiar arquitectura sin necesidad y aprobación.

```text
app/src/main/java/com/example/dialinkapp/
├── data/
│   └── Patient.kt
├── navigation/
│   └── AppNavigation.kt
├── repository/
│   └── FirestoreRepo.kt
├── screens/
│   ├── authentication/
│   │   ├── LoginPage.kt
│   │   └── SignUpPage.kt
│   ├── doctor/
│   │   ├── HomeDoctor.kt
│   │   └── PatientReport.kt
│   ├── nurse/
│   │   └── HomeNurse.kt
│   └── patient/
│       ├── Chat.kt
│       ├── Guide.kt
│       ├── History.kt
│       ├── HomePatient.kt
│       ├── Prescription.kt
│       ├── RecordLiquid.kt
│       └── RecordVitalSings.kt
├── ui/theme/
│   ├── Color.kt
│   ├── Theme.kt
│   ├── Type.kt
│   ├── Shape.kt
│   ├── Dimensions.kt
│   ├── StatusColors.kt
│   └── ThemePreview.kt
├── AuthViewModel.kt
└── MainActivity.kt
```

Esta estructura refleja la información comunicada por el equipo; verificarla contra el repositorio. Conservar `authentication` y los nombres actuales, incluidos posibles typos (`SingUpPage`, `RecordVitalSings`), salvo refactorización coordinada de todas las referencias y aprobada. No crear una segunda clase `Patient` sin revisar las existentes. Los recursos vectoriales se ubican en `app/src/main/res/drawable/`.

## 3. Perfiles y funcionalidades

- **Paciente**: acceso domiciliario, registro de constantes (peso, tensión arterial y otros campos según requisitos), registro de líquidos de diálisis, consulta de prescripción, historial, guías y formación, asistente automático, orientación sobre incidencias y citas. GSTI excluye la mensajería con enfermería.
- **Enfermería**: supervisión de pacientes asignados, revisión y validación de registros, recomendaciones, comunicación y escalado de incidencias.
- **Nefrólogo**: panel de pacientes asignados, alertas escaladas, informes/evolución, gestión de pautas y citas, pre-alta hospitalaria.
- No existe rol independiente de Cuidador. En el planteamiento académico un familiar puede ayudar al paciente usando su perfil. No presentar compartir credenciales como una solución segura para producción; un eventual acceso delegado formal requerirá diseño y autorización específicos.
- No agregar funcionalidades o roles fuera del alcance sin propuesta y aprobación. No automatizar cambios de tratamiento ni inventar umbrales de alerta: deben estar respaldados por requisitos clínicos validados. Diferenciar validación técnica del dato, estado administrativo y alerta clínica.

## 4. Autenticación y vinculación clínica

**Decisión aprobada: no existe registro libre convencional.**

1. Pre-alta hospitalaria: un nefrólogo autorizado registra al paciente en el programa, vincula su nefrólogo y enfermero/a de enlace y genera un código único de vinculación entregado en consulta.
2. `SignUpPage.kt` representa la activación de cuenta: DNI/NIE, código clínico y contraseña con confirmación. Validar la vinculación mediante backend de confianza, crear la cuenta en Firebase Auth y asociar el UID a la ficha clínica y al equipo asistencial. El rol lo determina el servidor, no el formulario.
3. `LoginPage.kt` representa el acceso habitual con correo asociado y contraseña en el MVP. El DNI/NIE se reserva para la activación clínica prevista. El acceso habitual por DNI requeriría una solución adicional segura. No inventar correos ni exponer búsquedas públicas DNI→correo.
4. Tras autenticar y verificar un perfil activo, navegar al panel correspondiente a su rol (`HomePatient`, `HomeNurse`, `HomeDoctor`; reconciliar las rutas reales existentes). No incluir selector de rol en el login ni registro libre de sanitarios. Eliminar pantallas protegidas del back stack al cerrar sesión y evitar regresar al acceso tras iniciar sesión.

Modelo Firestore aprobado para la implementación local de T-15:
- `users/{uid}`: identidad de acceso, `role`, `active` y referencia a paciente si corresponde. El acceso requiere `active` igual al booleano `true`.
- `patients/{patientId}`: identidad clínica, UID vinculado, identificadores del equipo asistencial y estado de activación.
- `activations/{activationId}` guarda las activaciones de paciente, invitaciones profesionales, verificadores y reservas de identidad. Solo es accesible desde el backend de confianza.

La ficha ficticia existente `patients/patient001` contiene `uid`, `name`, `surname`, `email`, `birthDate`, `phone`, `nephrologistId`, `nurseId`, `accountActivated` y `createdAt`. Conservar estos nombres al trabajar con las fichas. El campo `patientUid` de los registros es distinto de `uid` de la ficha.

### Revisión de enfermería (Tarea 11)

- Cada documento de `dailyRecords` y `exchanges` tiene una revisión independiente. El estado de las constantes solo describe esas constantes. Un intercambio nuevo queda pendiente aunque las constantes ya estén validadas.
- Se conserva la creación anterior. El paciente crea las constantes con `status: "PENDING"` y los intercambios sin campos de revisión. La ausencia de `status` equivale a `PENDING` únicamente si tampoco hay `reviewedBy`, `reviewedAt` ni `nurseNotes`. Así se admiten registros anteriores sin migración. No sobrescribir estados desconocidos ni revisiones parciales.
- Al confirmar, solo el enfermero activo asignado puede guardar una vez `status: "VALIDATED"`, `reviewedBy` (UID de Firebase Auth), `reviewedAt` (marca de tiempo del servidor) y `nurseNotes` (texto opcional de hasta 1000 caracteres, cadena vacía si se omite). Se conserva `notes` del paciente. La validación acredita la revisión de enfermería y no implica normalidad clínica.
- `FirestoreRepo.validateRecord` usa una transacción por documento y relee del servidor la revisión definitiva. Las reglas verifican la asignación vigente, el vínculo del intercambio con las constantes y los cuatro únicos campos modificables. Las lecturas existentes se mantienen. El paciente y los profesionales autorizados con acceso al documento también pueden leer sus campos de revisión.
- «Revisar registros» utiliza el listado de pacientes asignados. Solo al elegir una ficha se consultan sus constantes y, por cada registro, sus intercambios filtrados por `patientId`, `patientUid` y `dailyRecordId`. Actualizar el listado para ver nuevas tomas. Las reglas son locales hasta que el equipo autorice su publicación.

### Derivaciones a nefrología (Tarea 12)

- `incidents/{sourceType}_{sourceId}` es una colección interna de profesionales. Cada origen admite una incidencia. Las constantes y los intercambios tienen identificadores independientes incluso si sus documentos tienen el mismo ID.
- Se guardan exactamente `patientId`, `sourceType` (`DAILY_RECORD` o `EXCHANGE`), `sourceId`, `dailyRecordId`, `createdBy` (UID de enfermería), `createdAt` (hora del servidor), `reason` (motivo obligatorio con contenido visible, hasta 1000 caracteres) y `status` (`OPEN`). Para constantes, `sourceId` coincide con `dailyRecordId`. Para intercambios se comprueban la toma y sus constantes, incluidos los dos identificadores del paciente.
- La incidencia es independiente de la revisión. Puede derivarse un origen pendiente o validado. La derivación no escribe en `dailyRecords` ni en `exchanges`. El estado abierto solo indica que queda pendiente la valoración. No hay aviso automático ni atención urgente.
- `FirestoreRepo.loadReferralTarget` obtiene `nephrologistId` de la ficha vigente y comprueba si ya existe la incidencia. Se muestra ese identificador sin leer perfiles de terceros. `createIncident` vuelve a comprobar la asignación en una transacción. Las reglas exigen enfermero activo asignado, ficha activada y nefrólogo asignado con perfil activo. Si cambia el destinatario, se conserva el motivo para volver a comprobarlo y confirmar.
- El ID determinista y las reglas de creación para enfermería impiden sobrescrituras, borrados y duplicados concurrentes. El destinatario se deduce de la ficha actual. No se guarda una copia de la asignación ni se admite elegirla desde el formulario.
- Para la Tarea 13, `FirestoreRepo.loadAssignedIncidents()` sirve tanto a enfermería como a nefrología. Obtiene las fichas activadas asignadas al rol actual, consulta `incidents` por `patientId` de cada ficha y ordena por fecha descendente. Las reglas verifican la asignación vigente en cada lectura. Una reasignación revoca el acceso del profesional anterior incluso si creó la incidencia. El paciente no tiene acceso a esta colección. Las reglas se han probado en local y no se han publicado.

### Panel de nefrología (Tarea 13)

- En `nurseJourney`, «Cerrar sesión» del inicio de nefrología está en la barra superior fija. Comprobar que está visible y habilitado y pulsarlo directamente, sin `performScrollTo()`.

- `HomeDoctor` ofrece inicio, pacientes e incidencias. `DoctorViewModel` se vincula al UID de la sesión, cancela las cargas y descarta la búsqueda, los listados y el detalle al salir. El repositorio comprueba el UID y el perfil activo de nefrología en cada consulta profesional del panel.
- La lista y la ficha reutilizan los componentes de consulta de enfermería. El historial carga las constantes de la ficha seleccionada y los intercambios al abrir una medición. Cada registro muestra su propia revisión. El nefrólogo no valida, deriva ni modifica los registros clínicos.
- El detalle de una incidencia de constantes exige que coincidan el origen y la medición. Para líquidos se muestra solo la toma derivada con sus constantes, comprobando la ficha, el UID del paciente y el vínculo entre ambos registros. Si no se encuentra el origen exacto se ofrece reintentar.
- Los listados son consultas puntuales al servidor. Usar Actualizar para recoger cambios de asignación, nuevas derivaciones y resoluciones.

### Verificación local de nefrología (T-13.2)

- Desde PowerShell en la raíz, con el AVD `Pixel_8` disponible y los otros modos desactivados, ejecutar `$env:DIALINK_DOCTOR_ONLY = '1'` y después `npm.cmd run test:android`. Al terminar, quitar la variable con `Remove-Item Env:DIALINK_DOCTOR_ONLY`. El ejecutor inicia su propia instancia temporal y usa solo `demo-dialink`.
- `doctorJourney` recorre el panel con letra al 200 %, busca pacientes, consulta revisiones y abre dos derivaciones ficticias. La de constantes corresponde a `h-new` y la de líquidos a `hx-2` de `h-old`. Comprueba denegaciones desde el servidor y cambia de nefrólogo. Revisar las capturas en `.cache/doctor` para detectar recortes.
- Con el mismo modo, `node tests/android-persistence.mjs --firebase-only` dentro de `firebase emulators:exec` con Auth y Firestore permite verificar sesiones y permisos sin ADB. El equipo verificó los recorridos de los tres perfiles al cerrar T-13.2.

### Resolución de incidencias (T-14)

- Solo el nefrólogo activo asignado a la ficha activada puede pasar de `OPEN` a `RESOLVED` una vez. Se añaden exclusivamente `resolvedBy` (UID autenticado), `resolvedAt` (hora del servidor) y `resolutionNotes` (observación obligatoria con contenido visible, máximo 1000 caracteres). Las incidencias abiertas anteriores son compatibles. No corregir automáticamente estados desconocidos ni resoluciones parciales.
- El nefrólogo filtra por Todas, Abiertas o Resueltas. Tras consultar el origen, escribe la observación, pulsa Continuar y confirma. Si falla la operación se conserva el texto en el ViewModel y se puede reintentar o volver a editar. `FirestoreRepo.resolveIncident` lee la ficha y la incidencia en una transacción y relee la resolución del servidor. Si ya existía, se muestra la anterior sin sustituirla ni atribuirse el guardado.
- La resolución no modifica datos clínicos ni revisiones. Enfermería consulta estado, fecha y observación en Incidencias. «Registro derivado» en la revisión solo indica que ya se envió. El paciente sigue sin acceso. Las reglas son locales y no se han publicado.
- El listado consulta el origen por ID y paciente para mostrar la fecha de medición o el inicio y número de toma sin duplicar datos en Firestore. La barra del nefrólogo se organiza en dos filas cuando falta ancho.
- El modo `DIALINK_DOCTOR_ONLY` de T-13.2 incluye la resolución de la segunda toma, el reintento sin conexión, la consulta posterior desde enfermería y las pruebas de Compose a 320 × 560 dp con fuente al 200 %. Compara los documentos antes y después. Solo debe cambiar la incidencia de esa toma.

### Backend local y decisiones de T-15.2

- Solo Firebase Emulator Suite con Admin SDK en `demo-dialink`, manteniendo Spark. Desde PowerShell en la raíz, `npm.cmd run backend` inicia Auth, Firestore y Functions. Detener con Ctrl+C. Con los puertos libres, `npm.cmd run test:backend` inicia, prueba y detiene el entorno. Consultar [T-15.2](T-15.2.md) para instalación, secretos, contratos y recuperación.
- `checkProfessionalSession` verifica el token y relee el perfil activo. Cada operación deberá comprobar su propio permiso y asignación. Nunca incluir credenciales de servicio ni claves en Git o Android. Las reglas deniegan el acceso directo a `activations`.
- Acuerdos para próximas tareas según [T-15.1](T-15.1.md) · Mantener `birthDate` como Timestamp, DNI/NIE y correo únicos, sin conservar el documento original. Código aleatorio seguro de un uso y 48 horas, copia y borrador de correo con datos ficticios. Estados `ISSUED`, `LINKING`, `AWAITING_EMAIL` y `COMPLETED`. Verificar el correo antes del primer acceso clínico de cuentas nuevas. Conservar pacientes existentes y gestionar excepciones administrativamente sin añadir perfiles.

### Selector y prealta local (T-15.3)

- [T-15.3](T-15.3.md) añade `listNurses` y `createPreAdmission` para nefrología activa. Usar `node functions/prepare-secrets.js` una sola vez si falta `functions/.env.local` en una instalación nueva. No sustituir claves con reservas existentes.
- Enviar la fecha civil como `YYYY-MM-DD`. La ficha conserva `birthDate` como Timestamp a medianoche UTC. El responsable procede del token. La transacción comprueba ambos perfiles y crea la ficha pendiente, las dos reservas, la referencia privada de solicitud y la activación `ISSUED`.
- Generar un `requestId` aleatorio por formulario confirmado y conservarlo para los reintentos. Solo HTTP 201 entrega el código. HTTP 200 confirma una petición previa sin revelar el código. Un conflicto devuelve 409. No registrar el cuerpo de peticiones ni respuestas.
- La unicidad por documento en fichas históricas requiere reservas previas. Antes de mezclar datos antiguos, realizar el cotejo aprobado en T-15.1.

### Pendientes y regeneración local (T-15.4)

- [T-15.4](T-15.4.md) incorpora `listPendingPatients` y `regenerateCode` para el nefrólogo activo asignado. El listado devuelve `VALID`, `EXPIRED`, `LINKING` o `AWAITING_EMAIL`. Los dos primeros son estados de presentación derivados de `ISSUED` y la hora del servidor.
- Tras confirmar, enviar `patientId`, la `version` del listado y un `requestId` nuevo por operación. Solo 201 entrega el nuevo código. Reutilizar la misma petición si se pierde la respuesta. Un 200 reconoce la última regeneración sin revelar el secreto. Ante 409, actualizar el listado.
- Límite aprobado en T-15.5 de tres regeneraciones por ficha en una hora móvil (429). La transacción conserva los intentos y bloqueos, sustituye el verificador y aumenta la versión. No regenerar si se inició la vinculación.

### Pantallas de prealta hospitalaria (T-15.5)

- [T-15.5](T-15.5.md) integra la prealta y las pendientes desde Inicio de nefrología. El ViewModel pertenece a la entrada de navegación del profesional. Mostrar el código solo tras un 201 y mantenerlo únicamente en memoria hasta salir. Un 200 reconoce una operación anterior sin recuperar el secreto.
- Solo preparar el borrador externo tras la prealta con el correo confirmado. El listado de pendientes no proporciona correo. Tras regenerar, entregar en consulta o copiar a petición. No capturar el código ni enviar mensajes reales.
- Con el AVD Pixel_8, las claves locales de T-15.3 y los demás modos desactivados, usar `$env:DIALINK_ADMISSION_ONLY = '1'`, ejecutar `npm.cmd run test:android` y retirar la variable con `Remove-Item Env:DIALINK_ADMISSION_ONLY`. El ejecutor inicia Auth, Firestore y Functions en demo-dialink. Solo la copia temporal permite HTTP local. Mantener el manifiesto distribuido sin excepciones.

### Canje local de pacientes (T-16.1)

- [T-16.1](T-16.1.md) añade `redeemCode` por POST sin sesión en `demo-dialink`. Enviar solo `documentNumber`, `code` y `password` en JSON. El correo procede de la ficha. Un 200 indica que hay que iniciar sesión para verificar el correo. Un 400 es genérico también para documentos desconocidos, bloqueos y códigos consumidos.
- Parámetros provisionales de pruebas · Contraseña de 12 a 128 caracteres, 6 intentos por documento en 15 minutos y 60 por origen en un minuto. Desde el tercer código erróneo hay una espera progresiva de 30 segundos a 15 minutos. Las referencias privadas `attempts_` y `origin_` usan HMAC y no se reinician al regenerar.
- Al consumir, la transacción pasa de `ISSUED` a `LINKING`, reserva `operationId` y `reservedUid`, registra `consumedAt` y elimina `codeMac`. Solo el ganador crea la cuenta en Auth fuera de la transacción. Tras confirmarla, otra transacción pasa a `AWAITING_EMAIL`. La ficha sigue con `uid = null` y `accountActivated = false`, sin crear perfil.
- Si se pierde la respuesta, no repetir el alta a ciegas. Seguir la recuperación administrativa de T-16.1 por operación y UID. No vincular por correo ni reabrir códigos consumidos. Probar con `npm.cmd run test:backend`.

### Verificación y vinculación local (T-16.2)

- [T-16.2](T-16.2.md) incorpora `getActivationStatus` y `completeActivation` en `demo-dialink`. Ambas reciben POST con JSON `{}` y token de Auth. Buscan una única activación por `reservedUid` del token. Solo devuelven `state` y `emailVerified`. El cliente nunca indica qué cuenta o ficha consultar.
- Desde el canje, `linkMac` protege la correspondencia de operación, versión, UID, ficha, reserva de documento, correo y equipo. Si cambia la asignación antes de terminar o falta la huella en un canje anterior, detener la activación y revisar administrativamente. Las fichas activas anteriores conservan su acceso habitual.
- Exigir que Auth y el token renovado confirmen el mismo correo verificado. `completeActivation` crea el perfil activo `PATIENT`, vincula la ficha con `activatedAt` y pasa a `COMPLETED` con `completedAt` en una transacción. Solo reconocer un reintento con el vínculo íntegro. Nunca reparar ni reactivar perfiles automáticamente.
- Para T-16.3, distinguir perfil ausente de error de lectura o perfil inactivo al iniciar o restaurar sesión. Solo una operación propia reconocida en `AWAITING_EMAIL` permite una pantalla restringida, sin rol ni panel. Tras verificar, recargar la cuenta, renovar el token y completar. Releer perfil y ficha del servidor y comprobar el vínculo recíproco antes de abrir el panel. Mantener el acceso profesional actual.

### Activación Android local (T-16.3)

- [T-16.3](T-16.3.md) conecta el canje y la verificación solo en la copia de integración de `demo-dialink`. Conservar el formulario en memoria sin guardar documento, código ni contraseñas. Si la respuesta del canje es incierta, probar el acceso habitual y seguir T-16.1 antes de repetirlo.
- Solo un perfil ausente confirmado en el servidor permite consultar la activación propia. `PendingVerification` carece de rol y de rutas clínicas. El envío es manual y la espera provisional entre envíos es de 60 segundos en el ViewModel. Al comprobar, recargar Auth, renovar el token y consultar antes de completar. Si ya terminó, releer el perfil y la ficha sin repetir el cierre.
- Todos los pacientes requieren perfil activo y vínculo recíproco confirmado en el servidor. Mantener el acceso de fichas anteriores sin exigirles una activación privada. No habilitar el acceso de perfiles inactivos o incoherentes.
- Con Pixel_8, las claves locales existentes y los demás modos desactivados, usar `$env:DIALINK_ACTIVATION_ONLY = '1'`, ejecutar `npm.cmd run test:android` y retirar la variable con `Remove-Item Env:DIALINK_ACTIVATION_ONLY`. El buzón del emulador solo se consulta desde la prueba. Mantener el filtro del enlace de la CLI y las capturas sin secretos en `.cache/activation`.

### Registro profesional local (T-17.1)

- [T-17.1](T-17.1.md) añade la emisión administrativa con `node functions/inviteProfessional.js "Nombre" "Apellidos" "correo@example.invalid" NURSE` en una terminal interactiva, mientras se ejecuta `npm.cmd run backend`. Usar solo datos ficticios en `demo-dialink`. El hospital autoriza `NURSE` o `NEPHROLOGIST`. No hay función HTTP de emisión ni rol administrador.
- `professional_{digest}` con `kind = PROFESSIONAL` identifica la invitación. Comparte la reserva `email_{digest}` con la prealta de pacientes. Mantener `patient_{patientId}` sin campo `kind` para las activaciones de pacientes. El código individual se muestra una sola vez, caduca a las 48 horas y se consume al pasar a `LINKING`.
- `registerProfessional` recibe exclusivamente `email`, `code` y `password` por POST sin sesión. Comparte los límites y la respuesta de `redeemCode`. El canje deja la cuenta sin perfil en `AWAITING_EMAIL`. Reutilizar `getActivationStatus` y `completeActivation` con token renovado y cuerpo vacío. Al verificar, el servidor crea solo el perfil profesional con `name`, `surname`, `role` y `active = true` y cierra la invitación.
- Probar el backend con `npm.cmd run test:backend`.

### Registro profesional en Android (T-17.2)

- [T-17.2](T-17.2.md) separa «Activar mi cuenta de paciente» y «Registrarme como profesional». Las dos rutas reutilizan `SignUpPage` y `SignUpViewModel` con estado independiente. El registro profesional solo envía correo, código y contraseña a `registerProfessional`. Ante un resultado incierto, probar el inicio de sesión y seguir T-17.1 antes de repetir.
- La verificación restringida es común. `confirmActivation` relee el perfil activo del servidor con el mismo UID. Solo el rol de ese perfil determina el panel. Para pacientes se mantiene la comprobación recíproca de la ficha. No exigir una invitación a usuarios activos anteriores.
- El modo `DIALINK_ACTIVATION_ONLY` de T-16.3 incluye `activationJourney`, `registerDoctor` y `registerNurse`. Los secretos de prueba se entregan en memoria mediante un canal temporal de ADB en el AVD aislado. Usar exclusivamente datos ficticios. Revisar las capturas al 100 % y al 200 % en `.cache/professional`.

### Pautas de diálisis (T-18.2)

- [T-18.2](T-18.2.md) define las reglas locales de `patients/{patientId}/prescriptions/current` y `patients/{patientId}/prescriptionVersions/{versionId}`. Leer la vigente por ruta directa. Solo nefrología activa asignada consulta el historial y publica. Enfermería asignada y paciente vinculado solo consultan la vigente.
- Guardar ambos documentos idénticos en una operación atómica. Usar un ID nuevo, `previousVersionId` nulo en el alta o igual al ID visto al editar, `createdBy` del UID autenticado y `effectiveAt` del servidor. Ante conflicto, releer antes de confirmar otra edición. Nunca modificar versiones anteriores.
- Campos obligatorios de tratamiento · `exchangesPerDay`, `infusionVolumeMl`, `solutionType` y `dwellHours`. Textos opcionales · `catheterCare`, `diet` y `physicalActivity`. Sin topes clínicos ni vinculación automática con líquidos. Probar con `npm.cmd test` en `demo-dialink`.

### Gestión de pautas por nefrología (T-18.3)

- [T-18.3](T-18.3.md) añade «Pauta de diálisis» solo a la ficha de nefrología. La ruta recibe el ID de ficha. `PrescriptionViewModel` conserva el borrador en memoria por sesión y paciente. Consultar la vigente al abrir, volver o actualizar. El historial incluye todas las publicaciones, de más reciente a más antigua, con autor (UID) y hora de Madrid.
- El alta comienza en blanco. La edición recupera la vigente. Revisar los cambios antes de confirmar. `FirestoreRepo.publishPrescription` comprueba la ficha y la predecesora en una transacción. Ante respuesta incierta, reintentar con el mismo ID y contenido. Si ya existe la copia exacta, releer la vigente sin duplicar la publicación. Ante conflicto, conservar el borrador, mostrar la nueva vigente y volver a revisar los cambios antes de confirmar.
- Con Pixel_8 y los demás modos desactivados, usar `$env:DIALINK_PRESCRIPTION_ONLY = '1'`, ejecutar `npm.cmd run test:android` y retirar la variable con `Remove-Item Env:DIALINK_PRESCRIPTION_ONLY`. El recorrido usa Auth y Firestore de `demo-dialink` y guarda capturas en `.cache/prescription`. La consulta de paciente y enfermería se incorpora en T-18.4.

### Consulta de pautas (T-18.4)

- [T-18.4](T-18.4.md) conecta «Ver prescripción» del paciente y «Pauta de diálisis» en la ficha de enfermería. Compartir la vista de solo lectura y consultar únicamente la vigente. El paciente no proporciona un ID de ficha. Verificar el vínculo recíproco. En enfermería usar la ficha del listado y comprobar la asignación vigente mediante las reglas.
- Consultar el servidor al entrar o volver a la pantalla y con «Actualizar». Descartar la pauta anterior durante la carga, ante error y al salir. Solo una lectura correcta sin documento indica ausencia. Mostrar fecha y hora de Madrid y omitir los textos opcionales vacíos. «Preguntar a enfermería» mantiene el acceso provisional del paciente.
- El modo de integración de T-18.3 ejecuta primero `prescriptionJourney` y después `readPrescriptionJourney` al 200 % sobre las mismas publicaciones ficticias. Mantener el historial y la edición exclusivos de nefrología. Siguen pendientes los avisos.

### Pauta y registro de líquidos (T-18.5.1)

- [T-18.5.1](T-18.5.1.md) permite consultar la pauta vigente desde líquidos y volver con el formulario conservado. Usar el inicio del intercambio en Madrid para comparar con `effectiveAt`. La fecha de las constantes, el fin y la fecha de creación no determinan la pauta. Nunca rellenar el drenado con el volumen de infusión.
- Si la vigente ya era efectiva al inicio y el intercambio ya empezó, ofrecer del 1 al número prescrito y guardar `prescriptionVersionId`. En otro caso permitir el número manual positivo sin inventar una versión. No seleccionar una toma por defecto. Mantener `dailyRecordId`, la revisión independiente y los documentos antiguos sin cambios. No consultar el historial como paciente.
- Releer al volver y comprobar antes de crear. Si cambia la versión aplicable, conservar el borrador y revisar la toma. Reconocer primero un reintento ya guardado aunque haya cambiado la pauta. Las reglas locales comprueban la referencia opcional y el número según el inicio. No se han publicado.
- Para probar, con Pixel_8 y los demás modos desactivados, usar `$env:DIALINK_LIQUID_ONLY = '1'`, ejecutar `npm.cmd run test:android` y retirar la variable con `Remove-Item Env:DIALINK_LIQUID_ONLY`. El recorrido usa Auth y Firestore de `demo-dialink` y guarda capturas en `.cache/liquid`. Ejecutar también `npm.cmd test` para las reglas.

### Ajuste de pauta desde incidencias (T-18.5.2)

- [T-18.5.2](T-18.5.2.md) añade «Ajustar pauta de diálisis» al detalle de nefrología tras cargar el origen de una incidencia abierta. Usar el ID de la ficha de la incidencia y la misma ruta de gestión que desde Pacientes. Volver conserva el detalle. Publicar exige confirmación y mantiene intactos la incidencia, los registros y las revisiones.
- El modo `DIALINK_DOCTOR_ONLY` de T-13.2 crea una pauta desde la incidencia de constantes y consulta la vigente desde la de líquidos. Solo esta última se resuelve mediante la acción explícita de T-14.
- Para la revisión final de seguridad quedan pendientes la vinculación opcional de `prescriptionVersionId` y la comprobación de fechas futuras en las reglas de intercambios. No se han cambiado las reglas en esta tarea.

### Avisos internos de pauta (T-18.5.4)

- [T-18.5.4](T-18.5.4.md) añade a la transacción de publicación el aviso `users/{uid}/notifications/prescription_{versionId}`. Usar el UUID v4 de la publicación y el UID de la ficha activada. La vigente, la versión y el aviso se confirman juntos. El reintento de una versión idéntica no escribe ni reconstruye avisos anteriores.
- Guardar solo `type` (PRESCRIPTION_CREATED o PRESCRIPTION_UPDATED), `patientId`, `sourceId`, `createdAt` del servidor y `readAt` nulo. Solo el paciente activo vinculado consulta su ruta filtrando por patientId y puede pasar readAt una vez a la hora del servidor. Sin borrados, texto libre ni permisos para otros eventos.
- Probar las reglas locales con `npm.cmd test` en demo-dialink. No se han publicado.

### Bandeja de avisos del paciente (T-18.5.5)

- [T-18.5.5](T-18.5.5.md) añade la campana de Inicio sin contador. Escuchar un pendiente de la ficha vinculada mientras la sesión está en primer plano. Solo en la bandeja, consultar los últimos 20 por fecha descendente y ampliar de 20 en 20. El filtro «Solo pendientes» reinicia el límite. Índices locales en `firestore.indexes.json`.
- Abrir la vigente sin pasar ficha ni versión a la ruta. Marcar solo el aviso pulsado tras obtener una pauta del servidor. Si es posterior, indicarlo. Reintentar el marcado sin ocultar el tratamiento. Al salir de la sesión o pasar a segundo plano, cancelar las escuchas y limpiar la selección y los resultados.

### Verificación local de avisos (T-18.5.6)

- [T-18.5.6](T-18.5.6.md) reutiliza el modo `DIALINK_PRESCRIPTION_ONLY` de T-18.3. Con Pixel_8 y los demás modos desactivados, usar `$env:DIALINK_PRESCRIPTION_ONLY = '1'`, ejecutar `npm.cmd run test:android` y retirar la variable con `Remove-Item Env:DIALINK_PRESCRIPTION_ONLY`. Ejecutar `npm.cmd test` por separado para las reglas.
- Mantener el orden de los recorridos. Tras la publicación y la consulta, `notificationPages` prepara la segunda bandeja con 21 avisos ficticios para probar el pendiente fuera de la primera página. `notificationOffline` separa los fallos de consulta y marcado. `notificationLive` publica desde otra sesión con Inicio visible, en la bandeja y en segundo plano. Revisar las capturas de `.cache/notifications` al 100 % y al 200 %.
- Verificación local superada. El marcado concurrente exige un único escritor. El segundo cliente puede encontrar el aviso leído o recibir `permission-denied` al intentar sobrescribirlo. Su reintento debe terminar sin escribir y conservar exactamente la fecha del servidor. Mantener las reglas de marcado único.
- Quedan pendientes la escucha real con TalkBack y la pérdida de respuesta de un marcado ya enviado. Siguen pendientes para T-23 la vinculación opcional de `prescriptionVersionId` y el rechazo de fechas futuras en las reglas de intercambios.

### Modelo y reglas locales de citas (T-19.2)

- [T-19.1](T-19.1.md) y [T-19.2](T-19.2.md) definen `patients/{patientId}/appointments/{appointmentId}`. Exigir ficha activada y vínculo recíproco activo. Solo nefrología asignada gestiona. Enfermería asignada y paciente vinculado solo consultan.
- Crear en futuro y editar únicamente mientras tanto la fecha anterior como la nueva sean futuras. Una cita `SCHEDULED` puede cancelarse incluso vencida o marcarse realizada desde la hora prevista. Nunca cerrar automáticamente, reabrir ni borrar. Conservar `CANCELLED` y `COMPLETED`.
- En la futura transacción comparar `expectedRevisionId` con la revisión leída. Conservar petición e identificadores al reintentar. Alta, edición y cancelación exigen un aviso nuevo `users/{uid}/notifications/appointment_{appointmentId}_{revisionId}` con `sourceId` igual al ID de cita. La realización no genera aviso. Marcar en el futuro por clave completa, sin alterar los avisos de pauta.
- Quedan pendientes repositorio, bandeja mixta, ViewModel y pantallas. Mostrar fecha, hora de Madrid y días restantes en Inicio. Desde incidencias abiertas reutilizar el formulario general sin resolver la incidencia. G2 es conceptual. Probar reglas con `npm.cmd test` solo en `demo-dialink`. Reglas e índice sin publicar.

### Persistencia de citas (T-19.3)

- [T-19.3](T-19.3.md) incorpora en FirestoreRepo las consultas puntuales `loadNextAppointment`, `loadAppointments` y `loadAppointment`. Pasar el UID de sesión. El paciente omite la ficha y los profesionales indican la seleccionada. Presentar los instantes en Europe/Madrid. Solo una consulta correcta puede indicar ausencia.
- Nefrología prepara una vez la petición mediante `prepareAppointment`. Enviar a `saveAppointment` y conservarla íntegra ante respuesta incierta. Con `SAVED` o `ALREADY_APPLIED`, releer el detalle. Con `CONFLICT`, conservar el borrador por separado, recargar y exigir nueva revisión y confirmación. Nunca regenerar IDs automáticamente. La bandeja mixta sigue pendiente.
- Para comprobar solo la persistencia, con Pixel_8 y los demás modos desactivados, usar `$env:DIALINK_APPOINTMENT_ONLY = '1'`, ejecutar `npm.cmd run test:android` y retirar la variable con `Remove-Item Env:DIALINK_APPOINTMENT_ONLY`. El caso `appointmentPersistence` usa Auth y Firestore de demo-dialink sin recorrer pantallas.

### Gestión de citas por nefrología (T-19.4)

- [T-19.4](T-19.4.md) conecta «Citas» de la ficha y «Programar cita» desde una incidencia abierta con el mismo formulario. Volver conserva la incidencia. Programar no la resuelve. El listado y el detalle admiten consulta sin acciones de gestión para T-19.5.
- Interpretar el día del selector y los minutos en Madrid. En marzo rechazar la hora inexistente y en octubre elegir entre los dos desfases. Las vencidas quedan pendientes de confirmar. Solo se modifican programadas futuras. Cancelar y marcar como realizada requieren confirmación expresa.
- Conservar la petición completa ante respuesta incierta. Tras conflicto mostrar la cita recargada y revisar el borrador antes de volver a confirmar. Al perder acceso descartar los datos. Las pruebas focalizadas son `AppointmentViewModelTest` y `AppointmentScreenTest`. La interfaz usa datos ficticios sin Firebase. Quedan pendientes los otros perfiles, la bandeja y la integración de T-19.7.

### Consulta de citas por enfermería (T-19.5.1)

- [T-19.5.1](T-19.5.1.md) conecta «Citas» junto a «Pauta de diálisis» en la ficha asignada. En `appointmentScreens` solo nefrología proporciona `createEditor`. Sin editor se registran únicamente listado y detalle, con `FirestoreRepo()`, UID de sesión y ficha seleccionada. No añadir acciones de gestión en enfermería.
- Al reanudar la consulta se relee el servidor. Al pausar o salir se cancelan las cargas y se descartan los datos. El filtro se conserva en la misma entrada. Para la futura consulta de paciente usar rutas sin ficha y `patientId = null`.
- En T-19.7 ejecutar `AppointmentScreenTest` y la integración con reasignación y cambio de sesión. Revisar mensajes de validación, identificadores técnicos visibles, zona horaria, desplazamiento completo y TalkBack al 200 %.

### Bandeja de pautas y citas (T-19.6)

- [T-19.6](T-19.6.md) usa `PatientNotice` y la clave completa de cada aviso. La cita se identifica por `sourceId` y su revisión se obtiene de la clave. Conservar la consulta de pauta vigente y el marcado individual tras una lectura correcta.
- Hasta T-19.5.2 las citas muestran la indisponibilidad del detalle y quedan pendientes. Al registrar `appointment/{appointmentId}`, conectar `onAppointment` y usar `AppointmentNoticeFeedback` solo desde la bandeja, con el estado del lector de la sesión y ficha nula. El listado ordinario nunca marca avisos. Probar la integración en T-19.7.

### Citas del paciente (T-19.5.2)

- [T-19.5.2](T-19.5.2.md) muestra la próxima cita en Inicio y añade las rutas `appointments` y `appointment/{appointmentId}` en `PatientAppointments.kt`. Nunca pasar una ficha por la ruta. Usar `AppointmentsViewModel` con el UID de sesión y `patientId = null`. En `AppointmentList` y `AppointmentDetail`, `patient = null` identifica la consulta del propio paciente.
- `loadNext()` deja la próxima cita en `detail`. Solo `READY` con `detail` nulo indica ausencia. Consultar al entrar, volver o actualizar y limpiar al pausar. Los días restantes son de calendario en Madrid. La tarjeta solo usa región activa en caso de error, para no competir con la confirmación de guardado.
- La bandeja y el listado abren el mismo detalle. `AppointmentNoticeFeedback` solo se incluye si la pantalla anterior es la bandeja. El listado e Inicio nunca marcan avisos.
- Probar con `PatientAppointmentsTest` y `PatientAppointmentScreenTest`. Para T-19.7 queda la integración con Auth y Firestore emulados.

### Verificación local de citas (T-19.7)

- Pasaron los tres recorridos y la inspección final en el emulador. Con `disableNetwork()` la cancelación pudo quedar guardada y fallar la relectura. Verificar el documento antes de reintentar y conservar la revisión si ya se confirmó. Quedan pendientes TalkBack real, accesibilidad exhaustiva y seguimiento de la intermitencia de formularios.

- [T-19.7](T-19.7.md) amplía `DIALINK_APPOINTMENT_ONLY` de T-19.3. Usar Pixel_8 y desactivar los demás modos. En PowerShell desde la raíz, establecer `$env:DIALINK_APPOINTMENT_ONLY = '1'` y ejecutar `try { npm.cmd run test:android } finally { Remove-Item Env:DIALINK_APPOINTMENT_ONLY }`. Ejecutar `npm.cmd test` por separado para las reglas. Solo Auth y Firestore de `demo-dialink`.
- Mantener el orden. Tras `appointmentPersistence`, Node verifica las escrituras y el marcado concurrente. Sustituye las citas y los avisos de prueba de ese escenario, incluida la clave malformada, y conserva el aviso de pauta. `appointmentDoctor` gestiona las citas y `appointmentReaders` consulta esas mismas citas desde enfermería y paciente, abre el listado desde el asistente y comprueba el marcado individual y el cambio de cuenta.
- Revisar las capturas en `.cache/appointments197`. Ejecutar aparte `AppointmentScreenTest` y `PatientAppointmentScreenTest` para los recorridos con dobles. La comprobación de semántica y tamaños no acredita el foco ni la locución reales de TalkBack.

### Guías educativas del paciente (M-03)

- [M-03](M-03.md) sustituye la pantalla provisional de Guías por un listado con `LazyColumn` y el detalle `GuideDetail/{guideId}`. El contenido es fijo y está en `data/Guide.kt`. No usa Firebase ni ViewModel. Un identificador desconocido muestra un mensaje y permite volver.
- Los textos son resúmenes propios de las fuentes enlazadas y las ilustraciones `img_guide_*` son propias. No copiar textos ni imágenes de Rioja Salud, cuyo aviso legal exige autorización por escrito. Enlazar sin sugerir que la fuente, el SAS o el hospital aprueban DiaLink.
- Al añadir o cambiar contenido, comprobar la fuente y mostrarla en `resources`. No indicar cantidades, productos ni cambios de tratamiento. Mantener el aviso de que la guía no sustituye al equipo sanitario y de que la aplicación no atiende urgencias.
- Los enlaces se abren fuera de la aplicación con `LocalUriHandler`. Si ninguna aplicación puede abrirlos se ofrece «Reintentar». `PatientPlaceholderContent` sigue en `Guide.kt` porque lo usa Chat.
- [M-03.1](M-03.1.md) corrige los textos tras la revisión de Javier. El líquido turbio indica acudir al hospital sin esperar respuesta telefónica y se separa del aspecto dudoso. No poder drenar o infundir se separa de la lentitud. Los consejos tras colocar el catéter van en su propio apartado. Mantener las mismas advertencias en las guías de catéter e incidencias y el aviso previo a los enlaces externos.
- Probar con `GuideTest`, `GuideNavigationTest` y `PatientAccessibilityTest`.

### Asistente automático del paciente (T-20.1 a T-20.3)

- [T-20.1](T-20.1.md) y [T-20.2](T-20.2.md) recogen el diseño y la implementación. La ruta interna `Chat` abre «Asistente automático» desde la barra inferior, la opción y el icono de Inicio y «Abrir asistente automático» en la prescripción del paciente. Mantener Inicio justo debajo de un formulario nuevo de líquidos para que reciba la confirmación.
- `data/AssistantQuestion.kt` contiene 17 preguntas en ocho categorías. Conservar en `remember` solo la lista ordenada de IDs de consulta, incluidas las repeticiones, hasta reiniciar o destruir la composición. Con T-19.5.2 integrada, `appointmentDetails` enlaza con el listado `appointments`, sin abrir un detalle ni marcar avisos.
- [T-20.3](T-20.3.md) verificó el asistente en Pixel_8 con Auth y Firestore locales de `demo-dialink`. Con los demás modos desactivados, usar `$env:DIALINK_ASSISTANT_ONLY = '1'`, ejecutar `npm.cmd run test:android` y retirar la variable con `Remove-Item Env:DIALINK_ASSISTANT_ONLY`. Pasaron `patientJourney` y `assistantJourney`. Capturas al 100 % y al 200 % en `.cache/assistant`. Quedan pendientes la escucha y el foco reales de TalkBack.
- Usar preguntas y respuestas locales predefinidas, sin texto libre, IA, persistencia, Firebase ni envío a profesionales. Explicar que nadie atiende la conversación, registrar datos no comunica urgencias y el asistente no sustituye al equipo. Reservar la comunicación real para una posible ampliación independiente del TFG.
- Conservar las advertencias de M-03.1 y revisar clínicamente los textos antes de la entrega. No anticipar rutas de citas de T-19.5.2 ni alterar avisos.

### Reglas de seguridad obligatorias
- Denegar acceso si Firebase falla, no hay usuario autenticado, falta su perfil, está inactivo, el rol es desconocido o falla su lectura. Nunca asignar por defecto el rol paciente ni simular autenticación correcta en producción.
- No autorizar por listas de correos ni confiar en rutas UI. Aplicar reglas Firestore de mínimo privilegio y autorización del backend por UID, rol y asignaciones clínicas. Impedir que el cliente cambie su rol, vinculación o equipo.
- Activación mediante operación de servidor (Functions y Admin SDK en emuladores locales). No permitir que el cliente liste códigos/fichas pendientes ni cree perfiles autorizados. Código de alta entropía, uso único, caducidad, verificador protegido, límites de intentos y errores genéricos que eviten enumeración de usuarios. Prever consumo concurrente, reintentos y recuperación ante fallos parciales entre Auth y Firestore; no afirmar que ambas operaciones son una única transacción.
- No almacenar contraseñas en Firestore, logs ni estado persistente; no incluir credenciales, claves privadas, tokens o datos personales reales en el repositorio o prompts. Usar exclusivamente datos ficticios en pruebas. No registrar DNI, código o datos clínicos en logs.
- No desplegar ni cambiar reglas, proveedores, cuentas, facturación o recursos remotos Firebase sin aprobación expresa. Priorizar Firebase Emulator Suite para pruebas locales; Cloud Functions en producción puede requerir un plan con facturación. No activar servicios de pago.
- La recuperación de contraseña sigue pendiente. El aprovisionamiento de sanitarios se limita al backend local de T-17.1.

## 5. Sistema de diseño (ya definido)

Reutilizar los archivos de `ui.theme`. No introducir una paleta distinta por perfil ni reemplazar el tema.

- `AppTheme` aplica Material 3, tema claro de contraste medio por defecto, sin colores dinámicos. Tema oscuro preparado, pero no se considera validado. Usar `MaterialTheme.colorScheme` y sus parejas `on...`; evitar hexadecimales en las pantallas.
- Colores base generados con Material Theme Builder; en el esquema claro medio: primary `#003D3B`, primaryContainer `#187976`, secondary `#023F1B`, tertiary `#103665`, error `#740006`, background `#F4FBF9`, surface `#F5FBF7`. `Color.kt` es la fuente de verdad.
- Roboto nativa mediante `FontFamily.Default`, sin Google Fonts remotas. `AppTypography`: headlineLarge 28 sp, headlineMedium 24 sp, titleLarge 20 sp, bodyLarge 18 sp, bodyMedium 16 sp, bodySmall 14 sp, labelLarge 16 sp; usar estilos semánticos y respetar los demás valores de `Type.kt`.
- `AppShapes`: radios extraSmall 4 dp, small 8 dp (formularios), medium 12 dp (botones), large 16 dp (tarjetas), extraLarge 24 dp (diálogos). Especificar `shape` cuando el componente no lo adopte automáticamente.
- `Dimensions`: escala 4/8/16/24/32/48 dp, margen de pantalla y tarjeta 16 dp, separación de secciones 24 dp, botón mínimo 56 dp, campo mínimo 64 dp, objetivo táctil mínimo 48 dp, iconos 24/32/48 dp. Usar `heightIn(min = ...)` y permitir crecimiento con tamaño de texto; evitar alturas rígidas.
- Material Symbols Rounded, fill 0, weight 400, grade 0, optical size 24; preferir recursos XML vectoriales `ic_*.xml` y `painterResource`. No referenciar un recurso inexistente. Verificar los recursos antes de usarlos; si faltan, señalarlo y proponer cómo incorporarlos, sin romper la compilación.
- `StatusColors` (tema claro): éxito `#216E39` / `#E0F2E3`; advertencia `#8A5100` / `#FFF0D5`; alerta `#740006` / `#FFDAD6`; información `#254777` / `#D6E3FF`; pendiente `#4B5551` / `#E3EAE6`. Usar las parejas `on...` definidas. Errores de formularios con `MaterialTheme.colorScheme.error`; un registro guardado o validado no implica normalidad clínica.
- Texto de interfaz en español, claro y consistente; sin títulos innecesariamente en mayúsculas. Mantener el logo existente si lo hay; no crear uno oficial del SAS ni atribuir aprobación institucional.

## 6. Accesibilidad y UX

Objetivo WCAG 2.1 AA aplicado al contexto móvil y buenas prácticas Android. Contraste mínimo 4,5:1 para texto normal, 3:1 para texto grande y elementos no textuales relevantes. Comprobar las combinaciones reales, no afirmar cumplimiento global solo por la paleta. Área táctil mínima 48 × 48 dp.

- Etiquetas persistentes y unidades claras; estados y errores mediante texto e icono, nunca solo color. Descripciones accesibles en iconos interactivos; `contentDescription = null` si son decorativos y duplican el texto adyacente.
- Respetar escalado de fuente (`sp`), TalkBack, orden de foco y navegación por teclado cuando proceda. Permitir scroll y manejar teclado/insets sin superponer ni cortar contenido.
- Validar campos obligatorios, formatos y rangos coherentes con requisitos. Admitir separador decimal español donde corresponda. No introducir límites clínicos sin fuente o aprobación. Errores comprensibles junto a campos, carga, éxito y reintento; evitar envíos duplicados.
- Comprobar vistas previas y emulador, con tamaño de fuente aumentado y pantallas pequeñas. No confundir una preview con una prueba funcional.

## 7. Forma de trabajo con Codex

### Metodología de programación del equipo

- Respetar la sintaxis y la metodología utilizadas en clase. Seguir las instrucciones oficiales de configuración que proporciona el equipo y evitar alternativas innecesarias.
- Usar Kotlin y Jetpack Compose con una arquitectura MVVM sencilla. Exponer el estado de pantalla con `LiveData` y mantener `MutableLiveData` dentro del `ViewModel`.
- Lanzar las operaciones asíncronas con `viewModelScope.launch`. Usar funciones `suspend`, `await()` para las tareas de Firebase cuando esté disponible y `try/catch` para gestionar errores respetando la cancelación.
- Usar Firebase Authentication para la identidad y centralizar el acceso a Firestore en `repository/FirestoreRepo.kt`. Preferir clases de datos sencillas, nombres descriptivos y comentarios breves en español.
- Mantener solo las interfaces y mecanismos de sustitución imprescindibles para verificar la seguridad y las pruebas. Evitar capas, patrones, mecanismos de inyección y abstracciones innecesarias. Los dobles se definen en el código de pruebas.

### Convenciones de nomenclatura

- Escribir en inglés los paquetes, clases, funciones, variables, rutas, colecciones y campos de Firebase.
- Escribir en español los comentarios del código y los textos visibles de la aplicación.
- Usar los roles definitivos `PATIENT`, `NURSE` y `NEPHROLOGIST` en el código y en el campo `role` de Firestore.

### Cambios y verificación

- Las decisiones funcionales y de arquitectura se discuten con el equipo; implementar únicamente la tarea solicitada en cada prompt. Para tareas de análisis, no editar archivos.
- Antes de editar, revisar estado Git, archivos afectados, firmas, rutas, dependencias y reglas. Respetar cambios locales propios o del compañero. No usar operaciones destructivas (reset --hard, clean, force push, etc.). No hacer commits, push, merge o despliegues salvo solicitud expresa.
- Mantener cambios pequeños, cohesivos y fáciles de revisar; evitar duplicidades, refactorizaciones no relacionadas y dependencias innecesarias. Separar lógica de negocio/Firestore de los composables, siguiendo la arquitectura existente. No introducir una nueva capa o patrón sin justificación.
- Comentar lo necesario y mantener convenciones Kotlin del repositorio. No usar datos de prueba ni bypass de autenticación en código de producción; los previews y emuladores pueden usar datos ficticios claramente aislados.
- Verificar cambios con Gradle Wrapper desde la raíz en Windows (`.\gradlew.bat :app:assembleDebug` en PowerShell; `:app:testDebugUnitTest` y `:app:lintDebug` cuando proceda). En Unix, `./gradlew`. Confirmar tareas reales y entorno. No modificar JDK, SDK ni configuración global para forzar una compilación. Si una verificación no se ejecuta o falla, informar exactamente del motivo.
- Al finalizar, indicar en español: archivos modificados, cambios funcionales, decisiones/supuestos, pruebas realmente ejecutadas y resultado, pasos manuales y pendientes. No afirmar que algo compila o funciona si no se ha verificado.

## 8. Punto de partida conocido y prioridades inmediatas

Las tareas 01, 01.1 y 01.2 corrigieron el acceso provisional, separaron `FirestoreRepo` y limitaron las rutas a la sesión autorizada. `SignUpPage.kt` permite el canje local de pacientes. Enfermería dispone de revisión, derivación y consulta de resoluciones, y nefrología de un panel de consulta y resolución de incidencias. El estado de la configuración remota, las colecciones y las reglas de Firebase debe verificarse con el equipo.

El backend local incluye la prealta, la activación de pacientes y el registro profesional por invitación. El registro en Android se prueba exclusivamente en la copia aislada de `demo-dialink`.

## 9. Requisitos mínimos obligatorios de la asignatura

### Criterios de la profesora

- Pantalla de login y registro.
- Gestión de usuarios mediante Firebase Authentication.
- Variedad de composables, como textos, botones e imágenes.
- Barra de menú.
- Almacenamiento de datos en Firestore.
- Uso de uno o varios de estos componentes: `DatePicker`, `TimePicker`, `ExposedDropdownMenuBox` y `LazyColumn`.
- Comunicación entre pantallas mediante `composable`.

También se valorará el uso de componentes y funcionalidades no vistos en la asignatura.

### Aplicación en DiaLink

- `LoginPage` para el acceso habitual.
- `SignUpPage` para la activación clínica del paciente y pantalla de registro profesional mediante código individual del hospital, sin registro libre.
- Firebase Authentication para la gestión de usuarios.
- Composables variados, como textos, botones e imágenes, con el sistema de diseño existente.
- `NavigationBar` y `NavigationBarItem` para la barra de navegación adaptada a cada perfil.
- Cloud Firestore para almacenar información asistencial.
- `DatePicker` y `TimePicker` para citas y registros.
- `ExposedDropdownMenuBox` para formularios y selección de opciones.
- `LazyColumn` para historiales, pacientes, alertas y mensajes.
- Navegación con `NavHost` y `composable`, pasando parámetros entre pantallas.

Como funcionalidades adicionales, se valorará implementar autenticación por roles, vinculación clínica, reglas de seguridad, validaciones, escalado de incidencias y gráficas de evolución.

Mantener la metodología sencilla utilizada en clase, la nomenclatura en inglés, los comentarios en español y el sistema de diseño existente. Comprobar estos requisitos durante el desarrollo y en las pruebas finales.
