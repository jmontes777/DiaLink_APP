# DiaLink — Actualización del proyecto para Javier

**Fecha:** domingo, 13 de diciembre de 2026  
**Equipo:** Javier y Miguel  
**Próxima revisión con la profesora:** lunes, 14 de diciembre de 2026, antes de Navidad.

Este documento recoge lo que Miguel ha avanzado desde la actualización del 12/12, el estado real del código y las siguientes tareas. Sirve también como contexto para la IA que utilices para continuar el desarrollo. Complementa el documento del 12/12 (no lo sustituye): lo que allí se dice sobre Firebase, usuarios, ficha `patient001` y metodología sigue vigente salvo donde aquí se indique.

## 1. Lo primero: estado del repositorio

**Importante:** a fecha de este documento, los cambios de Miguel **no están subidos a GitHub**. Están en su copia local de `master`, sin commit, a la espera de revisarlos juntos. Hasta que Miguel haga commit y push, `git pull` no te traerá nada nuevo.

Cuando Miguel los suba (propuesta: en una rama de funcionalidad, por ejemplo `feature/patient-records`, para revisarlos antes de integrarlos en `master`):

```powershell
git status
git fetch
git switch feature/patient-records
git log -1 --oneline
```

Si tienes cambios locales, consérvalos y coordinad la integración antes de cambiar de rama. No incorpores `.idea/appInsightsSettings.xml` ni archivos generados.

Después, abre el proyecto, sincroniza Gradle y comprueba:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

## 2. Contexto y metodología (sin cambios)

DiaLink es un prototipo académico Android para el seguimiento de la diálisis peritoneal domiciliaria (PAI ERCA, SAS, marco MADEJA), no una plataforma clínica validada.

- Kotlin, Jetpack Compose, Material 3, Firebase Authentication y Cloud Firestore. Paquete `com.example.dialinkapp`.
- MVVM sencillo de clase: `ViewModel`, `LiveData` público con `MutableLiveData` privado, `viewModelScope.launch`, funciones `suspend`, `await()` y `try/catch` respetando la cancelación.
- Acceso a Firestore centralizado en `repository/FirestoreRepo.kt`.
- Código, rutas, colecciones y campos en inglés; comentarios y textos de interfaz en español.
- Sin dependencias ni capas nuevas, sin cambiar versiones. `AGENTS.md` de la raíz es la referencia.

## 3. Qué se ha hecho desde el 12/12

Todo lo siguiente afecta al **perfil paciente**. No se han tocado `AppNavigation.kt`, `AuthViewModel.kt`, `data/Patient.kt`, el tema (`ui/theme`) ni las reglas publicadas en la consola.

### 3.1. Menú del paciente y barra de navegación

- **`screens/patient/PatientBottomBar.kt` (nuevo):** `NavigationBar` + `NavigationBarItem` con Inicio, Historial, Guías y Chat (requisito «barra de menú»). Navega con `popUpTo("HomePatient")` y `launchSingleTop` para no acumular pantallas. Define constantes públicas con las rutas del paciente (`PATIENT_HOME_ROUTE`, `PATIENT_HISTORY_ROUTE`, `PATIENT_GUIDE_ROUTE`, `PATIENT_CHAT_ROUTE`), que deben coincidir con las de `AppNavigation.kt`.
- **`History.kt`, `Guide.kt`, `Chat.kt`:** solo se añade `bottomBar = { PatientBottomBar(...) }`; su contenido sigue siendo provisional.
- El icono de Inicio es provisional (`Icons.Rounded.Home`) porque falta `ic_home.xml` en `res/drawable/`. Historial usa `ic_monitoring`.

### 3.2. Pantallas del paciente adaptadas a los Moqups (fase 1)

Se han tomado como referencia las capturas de Moqups de la memoria (figuras 4.3 a 4.6).

- **`HomePatient.kt`:** cuadrícula 2×3 de botones teal (`primaryContainer` con texto blanco, ≈ 5,2:1) con los seis accesos de la memoria. Con la fuente por encima del 130 % pasa a una columna. Tarjeta «Próxima cita» (sin datos reales: «Las citas aún no están disponibles en la aplicación»), botón rojo «Notificar incidencia» desactivado con «Disponible próximamente», y cabecera «¡Hola!» / «Panel de Paciente» con acceso al chat y cierre de sesión. Se mantiene la `NavigationBar`.
  - Corrige los problemas de la auditoría: iconos blancos sobre fondo claro (1,05:1), texto de bienvenida con transparencia (3,95:1) y texto recortado al 200 %.
- **`PatientHeader.kt` (nuevo):** `PatientSubScreenTopBar`, la banda teal de las subpantallas con botón Volver.
- **`Prescription.kt`:** tarjetas «Pauta de diálisis», «Cuidado del catéter» y «Dieta y actividad», y botón «Preguntar a enfermería» que abre el chat. Como no existe todavía la colección de prescripciones, la app muestra «Tu prescripción todavía no está disponible en la aplicación…». Los datos del Moqup solo aparecen en la preview, marcados como ficticios.

### 3.3. Guardado en Firestore del registro diario (UC-0001, FRQ-0002, FRQ-0003, IRQ-0002, IRQ-0003)

- **`repository/FirestoreRepo.kt`** (archivo compartido, se ha **ampliado** sin tocar `readServerProfile`):
  - `suspend fun saveDailyRecord(weightKg, systolic, diastolic, orificeStatus, notes)` → colección `dailyRecords`.
  - `suspend fun saveExchange(exchangeNumber, drainedVolumeMl, appearance)` → colección `exchanges`.
  - El `patientUid` se obtiene siempre de `FirebaseAuth.getInstance().currentUser`, nunca del formulario. Si no hay sesión, lanza un error y no guarda.
- **`screens/patient/RecordVitalSignsViewModel.kt` (nuevo):**
  - `enum class OrificeStatus` (GOOD «Bien», MEDIUM «Medio», BAD «Mal»).
  - `sealed class SaveState` (`Idle`, `Saving`, `Saved`, `Error`), compartida por los dos formularios.
  - Funciones de validación técnica (`parseDecimal`, `validateVitalSigns`…) con coma decimal española.
  - `save(...)` valida, guarda con `viewModelScope.launch` y `try/catch` (relanza `CancellationException`) y expone el estado con `LiveData`. Ignora envíos mientras está en `Saving` o `Saved`; al editar un campo vuelve a `Idle`.
  - El constructor recibe la función de guardado (mismo patrón que `AuthViewModel` con `openSession`) para poder probarlo sin Firebase.
- **`screens/patient/RecordLiquidViewModel.kt` (nuevo):** `enum class LiquidAppearance` (CLEAR «Claro», CLOUDY «Turbio», HEMATIC «Hemático»), `EXCHANGE_NUMBERS = listOf(1, 2, 3)`, `validateLiquid(exchangeNumber, amount, appearance)` y el mismo guardado con estados.
- **`screens/patient/PatientFormFields.kt` (nuevo):** piezas comunes de los formularios: campo con etiqueta persistente, unidad y error junto al campo; `FormDropdownField` con `ExposedDropdownMenuBox`; botón «Guardar registro diario» con indicador «Guardando…» que se desactiva mientras guarda y después de guardar; mensajes con texto e icono (no solo color) y `StatusColors`:
  - Éxito (`ic_check_circle`): «Registro guardado. Queda pendiente de revisión por enfermería.»
  - Error (`ic_warning`): mensaje genérico con botón «Reintentar».
  - TalkBack anuncia el mensaje al aparecer.
- **`RecordVitalSings.kt`:** peso (kg), tensión sistólica y diastólica (mmHg), selector Bien / Medio / Mal accesible (texto + marca, rol de botón de opción), «Observaciones o síntomas» opcional y guardado real.
- **`RecordLiquid.kt`:** desplegables «Toma» (1–3) y «Aspecto» (Claro, Turbio, Hemático), volumen drenado (mL) y guardado real. Se ha quitado el campo de comentarios porque no está en IRQ-0003.

### 3.4. Pruebas

- **`app/src/test/.../PatientRecordValidationTest.kt` (nuevo):** 6 pruebas de validación (coma decimal, obligatorios, números no válidos, intercambios).
- **`app/src/test/.../PatientRecordSaveTest.kt` (nuevo):** 7 pruebas de los ViewModels con un guardado falso, siguiendo el patrón de `AuthViewModelTest` (`ArchTaskExecutor`): guardado correcto, datos no válidos sin envío, pulsaciones dobles con un solo envío, error y reintento, nuevo registro tras editar, intercambio válido e inválido, y error en intercambios.
- **`app/src/androidTest/.../AppNavigationTest.kt` (tuyo):** solo cambian los textos que busca: ahora pulsa «Registrar constantes» y comprueba el título «Registro de constantes». Revísalo.

## 4. Firestore: colecciones nuevas y reglas

### 4.1. Esquema propuesto (pendiente de aprobar entre los dos)

`dailyRecords/{autoId}` (IRQ-0002):

| Campo | Tipo Firestore | Uso |
|---|---|---|
| `patientUid` | string | UID de Firebase Auth del paciente |
| `createdAt` | timestamp | `serverTimestamp()` |
| `weightKg` | number | Peso en kg |
| `systolic` | number (entero) | Tensión sistólica en mmHg |
| `diastolic` | number (entero) | Tensión diastólica en mmHg |
| `orificeStatus` | string | `GOOD`, `MEDIUM` o `BAD` |
| `status` | string | Siempre `PENDING` al crearlo (estado administrativo, no clínico) |
| `notes` | string (opcional) | Observaciones o síntomas; solo si hay texto |

`exchanges/{autoId}` (IRQ-0003):

| Campo | Tipo Firestore | Uso |
|---|---|---|
| `patientUid` | string | UID de Firebase Auth del paciente |
| `createdAt` | timestamp | `serverTimestamp()` |
| `exchangeNumber` | number (entero) | Número de toma (1, 2, 3) |
| `drainedVolumeMl` | number | Volumen drenado en mL |
| `appearance` | string | `CLEAR`, `CLOUDY` o `HEMATIC` |

### 4.2. Reglas

Se ha añadido **`firestore.rules` en la raíz, como propuesta y SIN desplegar**:

- Mantiene la regla publicada de `users/{uid}` (lectura del propio perfil).
- En `dailyRecords` y `exchanges`, el paciente solo puede **crear** si su `users/{uid}` tiene `role == "PATIENT"` y `active == true`, si `patientUid == request.auth.uid` y `createdAt == request.time`, con los campos permitidos (`hasOnly`/`hasAll`), sus tipos, los valores de los enums y, en `dailyRecords`, `status == "PENDING"`.
- Solo puede **leer** sus propios documentos (los listados deben filtrar por `patientUid`).
- `update` y `delete` denegados: el paciente no puede cambiar `status`.
- Todo lo demás sigue denegado. Todavía no hay permisos para enfermería ni nefrología.

**Consecuencia:** con las reglas que hay publicadas ahora en la consola, **cualquier guardado desde la app falla con error de permisos** y la pantalla muestra «Reintentar». No se ha probado ningún guardado real. Antes de desplegar, probar las reglas en Firebase Emulator Suite y acordarlo entre los dos. No abrir la base en modo de prueba.

## 5. Decisiones y discrepancias con la memoria

- **IRQ-0002:** incluye «observaciones o síntomas» → se guarda como `notes` opcional.
- **IRQ-0003:** incluye «ID de registro diario», «hora de inicio» y «hora de fin». **No están implementados.** Las horas encajarían con un `TimePicker`; el vínculo con el registro diario exige decidir cómo se relacionan las dos pantallas. Por ahora ambos registros solo se relacionan por `patientUid` y fecha.
- **Número de toma:** IRQ-0003 dice «(1, 2, 3)» y FRQ-0003 «Toma 1, 2, 3, etc.». La app ofrece 1–3; las reglas solo exigen un entero ≥ 1 para no fijar en la seguridad una decisión de interfaz. Confirmar si hacen falta más tomas.
- **UC-0001, paso 3:** dice que el sistema valida que los campos estén «dentro de rangos normales». No hay rangos validados, así que **solo hay validación técnica** (obligatorios, números positivos, tensión entera, coma decimal). No hay umbrales ni alertas clínicas automáticas.
- **Login de los Moqups:** muestra DNI + selector de rol + logos del SAS y la Junta. Contradice la decisión aprobada en `AGENTS.md` (correo y contraseña, rol decidido por el servidor, sin atribuir la app al SAS). No se ha tocado `LoginPage.kt`. Habrá que actualizar la memoria.
- **«Ajustar pautas» del nefrólogo:** la memoria dice que se aplica «en tiempo real», pero `AGENTS.md` prohíbe automatizar cambios de tratamiento. Cuando se implemente, será un formulario con confirmación explícita del nefrólogo.
- **Diferencias visuales respecto a los Moqups:** sin icono de avisos (no hay notificaciones), títulos sin mayúsculas, colores siempre del tema (sin hexadecimales). La prescripción usa cabeceras azul, teal y verde, no rojo, porque en el tema el rojo significa alerta.
- **Nombre del paciente («¡Hola, Juan!»):** `AuthState.Authenticated` solo guarda `uid` y `role`. Mostrarlo requiere cambiar `AuthViewModel` y `FirestoreRepo`: pendiente de acordar.

## 6. Pruebas realizadas

- **13/12, 09:45:** `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest` → **BUILD SUCCESSFUL**. 26 pruebas unitarias, 0 fallos y 0 errores: `AuthViewModelTest` 12/12, `ExampleUnitTest` 1/1, `PatientRecordValidationTest` 6/6, `PatientRecordSaveTest` 7/7.
- **12/12, por la noche (tras la fase 1, antes del guardado en Firestore):** `AppNavigationTest` 3/3 en el emulador `Medium_Phone_API_37.0` (Android 17).
- **No realizado todavía:** `AppNavigationTest` tras el guardado, Lint, prueba manual en el emulador con la cuenta de paciente (cuadrícula, formularios, fuente al máximo) y cualquier escritura real en Firestore.

## 7. Problemas de entorno detectados

- **OneDrive bloquea `app/build`.** El proyecto de Miguel está en `OneDrive\Desktop`; OneDrive marca las carpetas generadas como de solo lectura y Gradle falla con «Unable to delete directory» o `AccessDeniedException`. No es un error del código. Solución temporal (con OneDrive en pausa, desde la raíz):

  ```powershell
  attrib -R "app\build\*" /S /D
  ```

  ```powershell
  Remove-Item -Recurse -Force "app\build"
  ```

  A medio plazo conviene tener el repositorio fuera de OneDrive (por ejemplo, `C:\dev\DiaLink_APP`).
- **`JAVA_HOME` sin definir** en la terminal de Miguel. Se usa el JDK de Android Studio solo en la ventana actual, sin cambiar la configuración global:

  ```powershell
  $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
  ```

## 8. Requisitos mínimos de la profesora

| Requisito | Estado a 13/12 |
|---|---|
| Pantalla de Login | Funcional y probada con Firebase real (sin cambios) |
| Pantalla de registro | Pendiente: activación clínica |
| Gestión de usuarios mediante Firebase Authentication | Acceso, persistencia y cierre probados; falta activación |
| Variedad de composables | Cuadrícula, tarjetas, formularios, selectores, iconos, indicador de carga y mensajes de estado |
| Barra de menú | **Hecha para el paciente** (`NavigationBar`); falta en los perfiles profesionales |
| Almacenamiento en Firestore | **Código de guardado hecho** (`dailyRecords`, `exchanges`); bloqueado por las reglas publicadas hasta desplegar la propuesta |
| DatePicker, TimePicker, ExposedDropdownMenuBox, LazyColumn | **`ExposedDropdownMenuBox` hecho** (toma y aspecto). Pendientes `TimePicker` (horas del intercambio), `DatePicker` (citas) y `LazyColumn` (historial, listas) |
| Comunicación entre pantallas con composable | Navegación funcional; falta pasar parámetros de negocio (p. ej. identificador de registro) |

## 9. Archivos compartidos y coordinación

- **Modificados por Miguel y que te afectan:** `FirestoreRepo.kt` (dos funciones nuevas) y `AppNavigationTest.kt` (dos textos).
- **No modificados:** `AppNavigation.kt`, `AuthViewModel.kt`, `data/Patient.kt`, `ui/theme/*`, `LoginPage.kt`, `SignUpPage.kt`, paneles de enfermería y nefrología, reglas publicadas.
- Si vas a editar `FirestoreRepo.kt` o el esquema, hacedlo coordinados y en ramas separadas.
- Queda por decidir quién desarrolla los perfiles de enfermería y nefrología.

## 10. Próximas tareas

1. Revisar juntos estos cambios, subirlos a una rama y fusionarlos.
2. Aprobar el esquema de `dailyRecords` y `exchanges`, probar `firestore.rules` en Emulator Suite y desplegarlas de forma coordinada. Probar también que un usuario no paciente o inactivo no puede escribir.
3. Probar en el emulador el guardado real, el error y el reintento, y la fuente al máximo.
4. Decidir el comportamiento sin conexión: `add().await()` espera la confirmación del servidor y la pantalla puede quedarse en «Guardando…».
5. Completar IRQ-0003 (horas con `TimePicker`, vínculo con el registro diario) y decidir el número máximo de tomas.
6. Historial del paciente con `LazyColumn` y navegación con identificador de registro.
7. Perfil de enfermería: lista de pacientes pendientes, «Validar sesión» (cambio de `status`), «Notificar incidencia» y reglas de lectura por asignación.
8. Perfil de nefrología: alertas, evolución, citas (`DatePicker`/`TimePicker`) y ajuste de pautas con confirmación explícita.
9. Menores: `ic_home.xml`, nombre del paciente en la cabecera, logo propio para el Login.

Para la revisión del lunes se puede enseñar: acceso real de los tres perfiles, menú del paciente con `NavigationBar`, pantallas adaptadas a los Moqups, formularios con validación y `ExposedDropdownMenuBox`, código de guardado en Firestore y propuesta de reglas. Presentar claramente que el guardado está bloqueado hasta desplegar las reglas y que los paneles profesionales siguen siendo provisionales.

## 11. Prompt para continuar con tu IA

Copia este bloque y adjunta este documento, el del 12/12 y el `AGENTS.md` de la raíz a tu IA. Si tu herramienta permite elegir modelo o esfuerzo: esfuerzo bajo para revisar archivos concretos, medio para implementar pantallas y alto para reglas de seguridad, activación y permisos. No es necesario repetir la auditoría global.

> Lee el AGENTS.md de la raíz del repositorio y los documentos de actualización de DiaLink del 12/12/2026 y del 13/12/2026 (el segundo resume lo que ha hecho Miguel). Somos Javier y Miguel. El Login real con Firebase de los tres perfiles funciona y existe la ficha ficticia patients/patient001 vinculada a los usuarios. Miguel ha implementado en el perfil paciente: NavigationBar, pantallas adaptadas a los Moqups (HomePatient, registro de constantes, registro de líquido y prescripción), validación técnica y guardado en Firestore de dailyRecords y exchanges desde FirestoreRepo, con estados de guardado en LiveData y pruebas unitarias. La propuesta firestore.rules de la raíz NO está desplegada, así que los guardados reales fallan por permisos hasta que la probemos en Emulator Suite y la despleguemos de forma coordinada. No vuelvas a configurar Firebase ni cambies la arquitectura, las dependencias o las versiones. Respeta las convenciones en inglés para el código y en español para los textos y comentarios, la metodología de clase (MVVM sencillo, LiveData, ViewModel, viewModelScope, funciones suspend, await, try/catch, FirestoreRepo y navegación Compose) y el sistema de diseño de ui/theme (sin hexadecimales en pantallas, StatusColors, Dimensions, recursos ic_* existentes, texto e icono en estados y errores). No inventes umbrales ni alertas clínicas, no automatices cambios de tratamiento, no introduzcas datos reales, registro libre, selector de rol ni bypass de seguridad. Revisa solo los archivos de la tarea que te indique y comprueba antes el estado de Git y las firmas reales. No modifiques elementos compartidos (AppNavigation.kt, AuthViewModel.kt, FirestoreRepo.kt, data/Patient.kt, el tema, el esquema de Firestore o las reglas) sin coordinarlo con Miguel. Antes de programar, indícame qué archivos necesitas modificar, con una breve descripción de cada cambio, y las dependencias con el trabajo de mi compañero; espera mi aprobación. Implementa únicamente la funcionalidad acordada, verifica con .\gradlew.bat :app:assembleDebug y :app:testDebugUnitTest (y las pruebas instrumentadas o Lint cuando proceda) e infórmame del resultado real; si algo no se puede ejecutar, dime exactamente por qué. Al final, resume en español: archivos modificados, decisiones tomadas, pruebas ejecutadas y pendientes. No hagas commits, push ni despliegues sin autorización. No repitas la auditoría global.

---

**Nota de alcance:** este documento se basa en el estado local del repositorio de Miguel el 13/12/2026, en las pruebas ejecutadas en su equipo y en la memoria (capítulos 3 y 4). Los cambios todavía no están en GitHub. No se ha modificado la configuración remota de Firebase ni se han desplegado reglas. No contiene contraseñas, UID ni datos personales reales.
