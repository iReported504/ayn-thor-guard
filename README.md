<div align="center">

# Thor Guard

**Memory, CPU and audio management for AYN Thor.**  
**Control de memoria, CPU y audio para AYN Thor.**

[Download APK / Descargar APK](../../releases/latest) · [English](#english) · [Español](#espanol) · [MIT License](LICENSE)

`Android 13` · `Firmware 1.0.0.377` · `v1.0`

</div>

<a id="english"></a>

## English

Thor Guard is a utility for AYN Thor designed to improve the dual-screen experience. It protects visible applications from specific system-initiated closures, lets you cap the CPU's maximum frequency, and provides audio profiles for the built-in speakers.

All four features work independently. Enable only the ones you need.

Thor Guard only aims to bring important features together in a single app. For underclocking, [ClusterTune](https://github.com/AurelioB/ClusterTune) is recommended: it is a specialized app with an established track record.

> [!IMPORTANT]
> **Thor Guard checks compatibility before applying any change.** It uses PServer, a service included in AYN's firmware that allows changes with elevated privileges. The application has been validated on the Thor Base, Pro and Max running Android 13 and firmware `1.0.0.377`. Read the [safety section](#safety).

| Top screen | Bottom screen |
| :---: | :---: |
| ![Thor Guard on the top screen](docs/main_top_en.png) | ![Thor Guard on the bottom screen](docs/main_bottom_en.png) |

**Contents:** [Features](#features) · [Compatibility](#compatibility) · [Installation](#installation) · [Safety](#safety) · [Recovery](#recovery) · [Technical details](#technical-details) · [Testing](#testing) · [Building](#building) · [Credits](#credits)

<a id="features"></a>

### 1. Features

| Feature | Description |
| :--- | :--- |
| **Memory** | Reduces visible application closures caused by Android's low-memory killer (`lmkd`). |
| **Retention** | Protects visible applications on both screens from AYN's **Clean Memory** button. |
| **Underclock** | Caps the CPU's maximum frequency using preset levels or manual values. |
| **Sound** | Applies equalization and gain to the built-in speakers using the Intense and Soft profiles. |

#### Why does Thor Guard exist?

Two mechanisms capable of closing applications during dual-screen use were identified in the analyzed firmware:

- **Android memory management:** interacting with the bottom screen can cause an application on the top screen to lose Android focus, even while it continues receiving gamepad input. During periods of memory pressure, `lmkd` may terminate that process. In one recorded closure, 2.9 GB of memory was still available.
- **AYN Clean Memory:** the cleanup mechanism preserves the most recent application, but not necessarily the one that remains visible on the other screen.

Memory and Retention address these mechanisms separately. Each feature is independent.

> [!NOTE]
> Thor Guard does not fix internal game or emulator crashes, nor does it guarantee that an application will never close. If memory is exhausted, the kernel can still terminate processes.

<a id="compatibility"></a>

### 2. Compatibility

| Model | Status |
| :--- | :--- |
| AYN Thor Base | **Validated** — Android 13, firmware `1.0.0.377`. |
| AYN Thor Pro | **Validated** — same processor and firmware as the Base. |
| AYN Thor Max | **Validated** — same processor and firmware as the Base. |
| AYN Thor Lite | Unsupported; uses Snapdragon 865 and different firmware. |

Thor Guard blocks operation on unsupported Android or firmware versions and checks the integrity of the system files used by each feature.

<a id="installation"></a>

### 3. Installation and usage

1. Download the APK from [Releases](../../releases/latest).
2. Install it on the console. If prompted by Android, allow installation from that source.
3. Open Thor Guard, select your language, and grant notification permission.
4. Enable the features you need **before launching your game or emulator**.

> [!WARNING]
> Enabling or disabling Memory may close applications running in the background. Save your progress before changing this setting.
>
> Thor Guard changes how Android manages RAM. With Memory enabled, Android will not close visible applications to free up memory.
>
> If a game or emulator uses up all available memory, the console can freeze completely and require a forced restart.
>
> A forced restart carries a real risk: unsaved progress is lost, and files being written at that moment, including save files, can be corrupted.
>
> Use this feature with caution.

While features are active, a persistent, silent notification displays their status. After a reboot, the application reapplies the selected features a few seconds after the first unlock, provided the compatibility checks succeed.

You can also manually add the **Thor Guard** tile to Android's Quick Settings panel. It controls Memory and Retention together. The **Help** screen explains each option and allows you to change the language.

<a id="safety"></a>

### 4. Safety and permissions

Thor Guard is designed to change reversible settings without altering files required to boot the console.

- **Firmware validation:** checks the Android and firmware versions. The compatibility lock cannot be bypassed through the application.
- **Integrity:** each feature checks the system files it uses. If a change is detected, activation is blocked and the affected file is identified. Memory verifies `lmkd` and its configuration file using SHA-256.
- **Normal shutdown:** removes changes during shutdown and reapplies them only after the next unlock and compatibility checks.
- **Unexpected power loss:** Memory and Retention settings may persist until Thor Guard checks the system. CPU caps and the audio effect are removed on power-off.
- **Uninstallation or data clearing:** a helper process detects the operation and is designed to remove Thor Guard's changes.
- **Permissions:** start on boot, notifications, persistent notification handling, and audio settings modification. The app does not request Internet access.

> [!CAUTION]
> **Before installing an OTA firmware update**, uninstall Thor Guard and verify that its changes have been removed. Do not reinstall it until a version has been validated for the new firmware.
>
> If you update with something enabled and the new firmware still includes PServer, Thor Guard turns it off on boot and notifies you. It does not touch your games or data.
>
> AYN update path: **Settings → System → Odin FOTA** (the system update entry).

<a id="recovery"></a>

### 5. Recovery and troubleshooting

If a feature cannot be enabled, first check the firmware version and the application's compatibility messages.

To remove changes, disable the features in Thor Guard or uninstall the application. In version 1.0 uninstallation tests, cleanup completed in under 20 seconds.

<details>
<summary><strong>Manual recovery through ADB (last resort)</strong></summary>

Use this procedure only if Thor Guard cannot be opened and settings remain applied, for example after unexpected power loss. These commands are specific to the validated firmware; do not assume they are valid for other versions.

> [!WARNING]
> Save your progress and close your games. Changing `lmkd` settings may terminate background processes. This procedure also deletes the entire Clean Memory allowlist, including manually added applications.

1. Uninstall Thor Guard.
2. Reboot the console.
3. Enable USB debugging, connect the console to a PC with ADB, and authorize the connection.
4. Run:

   ```bash
   adb shell device_config put lmkd_native use_new_strategy true
   adb shell device_config delete lmkd_native use_new_strategy
   adb shell device_config put lmkd_native critical 0
   adb shell device_config delete lmkd_native critical
   adb shell device_config put lmkd_native kill_timeout_ms 100
   adb shell device_config delete lmkd_native kill_timeout_ms
   adb shell settings delete system app_whiteList
   ```

   The first six commands restore the documented `lmkd` values: they first write the original value, then delete the override so that the change takes effect even if Android had no record of the setting. The last command removes the Clean Memory allowlist.

5. Verify the result:

   ```bash
   adb shell "getprop | grep lmkd_native"
   adb shell settings get system app_whiteList
   ```

   The first command should return empty values (`[]`) or no output; the second should return `null`.

</details>

<a id="technical-details"></a>

### 6. Technical details

<details>
<summary><strong>Memory — lmkd configuration</strong></summary>

Uses PServer to apply the following values:

| Parameter | Value |
| :--- | :--- |
| `lmkd_native/use_new_strategy` | `false` |
| `lmkd_native/critical` | `201` |

For `lmkd` to read these values, Thor Guard also changes `kill_timeout_ms` from 100 to 101, the setting that triggers the reload.

On the analyzed firmware, this configuration restricts `lmkd` terminations to processes with an `oom_score_adj` of 201 or higher. Visible applications have values of 200 or lower. It does not disable the kernel's out-of-memory termination mechanism.

</details>

<details>
<summary><strong>Retention — protected application allowlist</strong></summary>

Keeps the `app_whiteList` system setting updated with applications visible on both screens. When an application is no longer visible, it loses this dynamic protection. Disabling Retention restores the previous list.

</details>

<details>
<summary><strong>Underclock — CPU frequency caps</strong></summary>

Applies caps to `scaling_max_freq` for each core group and sets the attribute to read-only to prevent AYN's service from raising the limit. This is a virtual kernel file (sysfs); the changes do not persist after power-off.

It does not modify minimum frequencies, the GPU, or CPU governors. If another application already controls the caps, Thor Guard yields control.

Maximum frequencies by core group, in GHz:

| Level | Efficiency (0–2) | Performance (3–6) | Prime (7) |
| :--- | ---: | ---: | ---: |
| Deep | 1.46 | 1.79 | 1.84 |
| Moderate | 1.67 | 2.19 | 2.34 |
| Relaxed | 1.79 | 2.46 | 2.59 |
| Manual (minimum allowed) | 0.90 | 1.65 | 1.84 |

Temperature reduction and performance impact depend on the workload.

</details>

<details>
<summary><strong>Sound — Android Dynamics Processing</strong></summary>

Uses Android's standard dynamics processing effect on the global audio output. It does not use PServer or write to system settings.

It includes the Intense and Soft profiles. It is designed to suspend the effect with headphones, Bluetooth, or USB and yield to other audio processing applications. Some emulators may use audio paths that bypass the effect.

</details>

<a id="testing"></a>

### 7. Testing and performance

Thor Guard has been tested on an AYN Thor Base running the validated firmware. Testing covered all four features, protection of apps on both screens from Clean Memory, settings restoration, behavior during reboots, app updates, and uninstallation, and the manual ADB recovery procedure.

With all four features enabled and no audio playing, Thor Guard uses about 0.3% of one CPU core. With all of them disabled it uses no CPU. Initial Underclock tests show lower temperatures with lower frequency caps, although the impact depends on the game and workload.

The screen with the console rotated, extended sessions, and audio behavior across all usage conditions remain unverified.

<a id="building"></a>

### 8. Building from source

Requirements: JDK 17, Python 3, Android SDK Platform `android-33`, Android SDK Build-Tools `34.0.0`, and Git Bash. The project does not use Gradle.

From the project root, run:

```bash
sh build.sh
```

The APK is generated in `out/`. The first build creates a signing key in `signing/`. An APK signed with a different key cannot be installed as an update over the published APK; uninstall the existing version first.

To support a new firmware version, validate the application in that environment and register its fingerprint and corresponding SHA-256 hashes in `Compat.java`, `src/assets/common.sh`, and `Sound.java`.

<a id="credits"></a>

### 9. Credits and license

- **[Aurelio Bernal — ClusterTune](https://github.com/AurelioB/ClusterTune):** author of the PServer access method used by Memory, Retention, and Underclock. `PServer.java` is adapted from `PServerHostLauncher.kt` (ClusterTune 1.5.0), distributed under the MIT license. ClusterTune also inspired the approach of capping CPU frequency through PServer, making the cap read-only, and the Deep level values, which match ClusterTune's large profile for Thor.

The remaining code and scripts are original to the project. Third-party notices are available in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) and within the APK.

Thor Guard is an independent project, not affiliated with AYN, distributed under the [MIT license](LICENSE), without warranty.

---

<a id="espanol"></a>

## Español

Thor Guard es una utilidad para AYN Thor diseñada para mejorar la experiencia de uso de sus dos pantallas. Protege las aplicaciones visibles frente a determinados cierres del sistema, permite limitar la frecuencia máxima de la CPU y ofrece perfiles de audio para los altavoces integrados.

Las cuatro funciones son independientes: puedes activar únicamente las que necesites.

Thor Guard solo busca unificar funciones importantes en una sola aplicación. Para el underclock se recomienda [ClusterTune](https://github.com/AurelioB/ClusterTune), una aplicación especializada que ya tiene trayectoria.

> [!IMPORTANT]
> **Thor Guard comprueba la compatibilidad antes de aplicar cualquier cambio.** Utiliza PServer, un servicio incluido en el firmware de AYN que permite realizar cambios con privilegios elevados. La aplicación está validada en la Thor Base, Pro y Max con Android 13 y firmware `1.0.0.377`. Lee la sección de [seguridad](#seguridad).

| Pantalla superior | Pantalla inferior |
| :---: | :---: |
| ![Thor Guard en la pantalla superior](docs/main_top_es.png) | ![Thor Guard en la pantalla inferior](docs/main_bottom_es.png) |

**Contenido:** [Funciones](#funciones) · [Compatibilidad](#compatibilidad) · [Instalación](#instalacion) · [Seguridad](#seguridad) · [Recuperación](#recuperacion) · [Detalles técnicos](#detalles-tecnicos) · [Pruebas](#pruebas) · [Compilación](#compilacion) · [Créditos](#creditos)

<a id="funciones"></a>

### 1. Funciones

| Función | Descripción |
| :--- | :--- |
| **Memoria** | Reduce los cierres de aplicaciones visibles provocados por el gestor de memoria de Android (`lmkd`). |
| **Retención** | Protege las aplicaciones visibles en ambas pantallas frente al botón **Clean Memory** de AYN. |
| **Underclock** | Limita la frecuencia máxima de la CPU mediante niveles predefinidos o valores manuales. |
| **Sonido** | Aplica ecualización y ganancia a los altavoces integrados mediante los perfiles Intenso y Suave. |

#### ¿Por qué existe Thor Guard?

En el firmware analizado se identificaron dos mecanismos que pueden cerrar aplicaciones mientras se utilizan las dos pantallas:

- **Gestión de memoria de Android:** al interactuar con la pantalla inferior, una aplicación abierta en la superior puede perder el foco de Android aunque siga recibiendo entradas del mando. Durante episodios de presión de memoria, `lmkd` puede terminar ese proceso. En uno de los cierres registrados todavía había 2,9 GB de memoria disponible.
- **Clean Memory de AYN:** el mecanismo de limpieza conserva la aplicación más reciente, pero no necesariamente la que permanece visible en la otra pantalla.

Memoria y Retención actúan sobre estos mecanismos por separado. Cada función es independiente.

> [!NOTE]
> Thor Guard no corrige errores internos de juegos o emuladores, ni garantiza que una aplicación nunca se cierre. En condiciones de agotamiento de memoria, el kernel conserva la capacidad de terminar procesos.

<a id="compatibilidad"></a>

### 2. Compatibilidad

| Modelo | Estado |
| :--- | :--- |
| AYN Thor Base | **Validado** — Android 13, firmware `1.0.0.377`. |
| AYN Thor Pro | **Validado** — mismo procesador y firmware que la Base. |
| AYN Thor Max | **Validado** — mismo procesador y firmware que la Base. |
| AYN Thor Lite | No compatible; utiliza Snapdragon 865 y un firmware diferente. |

Thor Guard bloquea su funcionamiento en versiones de Android o firmware no admitidas y comprueba la integridad de los archivos del sistema que utiliza cada función.

<a id="instalacion"></a>

### 3. Instalación y uso

1. Descarga el APK desde [Releases](../../releases/latest).
2. Instálalo en la consola. Si Android lo solicita, autoriza la instalación desde esa fuente.
3. Abre Thor Guard, selecciona el idioma y concede el permiso de notificaciones.
4. Activa las funciones que necesites **antes de iniciar el juego o emulador**.

> [!WARNING]
> Activar o desactivar Memoria puede provocar el cierre de aplicaciones que estén en segundo plano. Guarda tu progreso antes de cambiar este ajuste.
>
> Thor Guard modifica la forma en que Android gestiona la memoria RAM. Con Memoria activada, Android no cerrará las aplicaciones visibles para liberar memoria.
>
> Si un juego o emulador agota toda la memoria disponible, la consola puede congelarse por completo y necesitar un reinicio forzado.
>
> Un reinicio forzado tiene un riesgo real: se pierde el progreso no guardado y pueden dañarse los archivos que se estén escribiendo en ese momento, incluidas las partidas guardadas.
>
> Utiliza esta función con precaución.

Cuando hay funciones activas, una notificación persistente y silenciosa indica su estado. Tras reiniciar, la aplicación vuelve a aplicar las funciones seleccionadas unos segundos después del primer desbloqueo, siempre que las comprobaciones de compatibilidad sean satisfactorias.

También puedes añadir manualmente el mosaico **Thor Guard** al panel de ajustes rápidos de Android. Este controla Memoria y Retención de forma conjunta. La pantalla **Ayuda** permite consultar el funcionamiento de las opciones y cambiar el idioma.

<a id="seguridad"></a>

### 4. Seguridad y permisos

Thor Guard está diseñado para modificar ajustes reversibles, sin alterar archivos necesarios para el arranque de la consola.

- **Validación del firmware:** comprueba la versión de Android y el firmware. No admite saltarse el bloqueo de compatibilidad.
- **Integridad:** cada función comprueba los archivos del sistema que utiliza. Si detecta una modificación, impide su activación e informa del archivo afectado. Memoria verifica `lmkd` y su archivo de configuración mediante SHA-256.
- **Apagado normal:** retira los cambios durante el apagado y solo los reaplica después del desbloqueo y las comprobaciones del siguiente arranque.
- **Apagado inesperado:** los ajustes de Memoria y Retención pueden permanecer hasta que Thor Guard revise el sistema. Los límites de CPU y el efecto de audio se eliminan al apagar.
- **Desinstalación o borrado de datos:** un proceso auxiliar detecta la operación y está diseñado para retirar los cambios de la aplicación.
- **Permisos:** inicio con el dispositivo, notificaciones, mantenimiento del aviso persistente y modificación de ajustes de audio. No solicita acceso a Internet.

> [!CAUTION]
> **Antes de actualizar el firmware por OTA**, desinstala Thor Guard y verifica que sus cambios se hayan retirado. No vuelvas a instalarlo hasta que exista una versión validada para el nuevo firmware.
>
> Si actualizas con algo activado y el firmware nuevo conserva PServer, Thor Guard lo desactiva al arrancar y te avisa. No toca tus juegos ni tus datos.
>
> Ruta de actualización de AYN: **Configuración → Sistema → Actualización del sistema**.

<a id="recuperacion"></a>

### 5. Recuperación y solución de problemas

Si una función no se activa, comprueba primero la versión del firmware y los mensajes de compatibilidad de la aplicación.

Si necesitas retirar los cambios, desactiva las funciones desde Thor Guard o desinstala la aplicación. En las pruebas de desinstalación de la versión 1.0, la limpieza finalizó en menos de 20 segundos.

<details>
<summary><strong>Recuperación manual mediante ADB (último recurso)</strong></summary>

Utiliza este procedimiento únicamente si Thor Guard no puede abrirse y quedan ajustes aplicados, por ejemplo, tras un apagado inesperado. Las órdenes corresponden al firmware validado; no deben asumirse válidas para otras versiones.

> [!WARNING]
> Guarda tu progreso y cierra los juegos. Los cambios de configuración de `lmkd` pueden cerrar procesos en segundo plano. El procedimiento también borra la lista completa de aplicaciones protegidas de Clean Memory, incluidas las añadidas manualmente.

1. Desinstala Thor Guard.
2. Reinicia la consola.
3. Activa la depuración USB, conecta la consola a un PC con ADB y autoriza la conexión.
4. Ejecuta:

   ```bash
   adb shell device_config put lmkd_native use_new_strategy true
   adb shell device_config delete lmkd_native use_new_strategy
   adb shell device_config put lmkd_native critical 0
   adb shell device_config delete lmkd_native critical
   adb shell device_config put lmkd_native kill_timeout_ms 100
   adb shell device_config delete lmkd_native kill_timeout_ms
   adb shell settings delete system app_whiteList
   ```

   Las primeras seis órdenes restauran los valores documentados de `lmkd`: primero escriben el valor original y después eliminan la personalización para que el cambio se aplique incluso si Android no tenía registrado el ajuste. La última elimina la lista de Clean Memory.

5. Comprueba el resultado:

   ```bash
   adb shell "getprop | grep lmkd_native"
   adb shell settings get system app_whiteList
   ```

   La primera orden debe devolver valores vacíos (`[]`) o ninguna salida; la segunda debe devolver `null`.

</details>

<a id="detalles-tecnicos"></a>

### 6. Detalles técnicos

<details>
<summary><strong>Memoria — configuración de lmkd</strong></summary>

Utiliza PServer para aplicar los siguientes valores:

| Parámetro | Valor |
| :--- | :--- |
| `lmkd_native/use_new_strategy` | `false` |
| `lmkd_native/critical` | `201` |

Para que `lmkd` lea estos valores, Thor Guard cambia también `kill_timeout_ms` de 100 a 101: es el ajuste que provoca la recarga.

En el firmware analizado, esta configuración restringe las terminaciones de `lmkd` a procesos con `oom_score_adj` igual o superior a 201. Las aplicaciones visibles tienen valores de 200 o inferiores. No desactiva el mecanismo de terminación por falta de memoria del kernel.

</details>

<details>
<summary><strong>Retención — lista de aplicaciones protegidas</strong></summary>

Mantiene actualizado el ajuste de sistema `app_whiteList` con las aplicaciones visibles en ambas pantallas. Cuando una aplicación deja de estar visible, deja de recibir esta protección dinámica. Al desactivar Retención, se restaura la lista previa.

</details>

<details>
<summary><strong>Underclock — límites de frecuencia de la CPU</strong></summary>

Aplica límites a `scaling_max_freq` para cada grupo de núcleos y deja el atributo en modo de solo lectura para impedir que el servicio de AYN eleve el límite. Se trata de un archivo virtual del kernel (sysfs); los cambios no persisten después de apagar.

No modifica las frecuencias mínimas, la GPU ni los gobernadores de CPU. Si otra aplicación ya controla los límites, Thor Guard cede el control.

Frecuencias máximas por grupo de núcleos, en GHz:

| Nivel | Eficiencia (0–2) | Rendimiento (3–6) | Principal (7) |
| :--- | ---: | ---: | ---: |
| Profundo | 1,46 | 1,79 | 1,84 |
| Moderado | 1,67 | 2,19 | 2,34 |
| Relajado | 1,79 | 2,46 | 2,59 |
| Manual (mínimo permitido) | 0,90 | 1,65 | 1,84 |

La reducción de temperatura y el impacto en el rendimiento dependen de la carga de trabajo.

</details>

<details>
<summary><strong>Sonido — procesamiento dinámico de Android</strong></summary>

Emplea el efecto estándar de procesamiento dinámico de Android sobre la salida global. No utiliza PServer ni realiza escrituras en el sistema.

Incluye los perfiles Intenso y Suave. Está diseñado para suspender el efecto con auriculares, Bluetooth o USB y ceder ante otras aplicaciones de procesamiento de audio. Algunos emuladores pueden utilizar rutas de audio que omitan el efecto.

</details>

<a id="pruebas"></a>

### 7. Pruebas y rendimiento

Thor Guard se ha probado en una AYN Thor Base con el firmware validado. Se ha comprobado el funcionamiento de las cuatro funciones, la protección de aplicaciones en ambas pantallas frente a Clean Memory, la restauración de ajustes, el comportamiento durante reinicios, actualizaciones de la app y desinstalaciones, y el procedimiento de recuperación mediante ADB.

Con las cuatro funciones activadas y sin audio en reproducción, Thor Guard utiliza alrededor del 0,3 % de un núcleo de la CPU. Con todas desactivadas no consume CPU. Las pruebas iniciales de Underclock muestran una reducción de temperatura al aplicar límites más bajos, aunque su impacto depende del juego y de la carga de trabajo.

La pantalla con la consola girada, las sesiones prolongadas y el comportamiento del audio en todas las condiciones de uso siguen pendientes de validación.

<a id="compilacion"></a>

### 8. Compilación desde el código fuente

Requisitos: JDK 17, Python 3, Android SDK Platform `android-33`, Android SDK Build-Tools `34.0.0` y Git Bash. El proyecto no utiliza Gradle.

Desde la raíz del proyecto, ejecuta:

```bash
sh build.sh
```

El APK se genera en `out/`. La primera compilación crea una clave de firma en `signing/`. Un APK firmado con una clave diferente no puede instalarse como actualización sobre el APK publicado: es necesario desinstalar primero la versión existente.

Para incorporar un nuevo firmware, se debe validar la aplicación en ese entorno y registrar el fingerprint y los hashes SHA-256 correspondientes en `Compat.java`, `src/assets/common.sh` y `Sound.java`.

<a id="creditos"></a>

### 9. Créditos y licencia

- **[Aurelio Bernal — ClusterTune](https://github.com/AurelioB/ClusterTune):** autor del método de acceso a PServer utilizado por Memoria, Retención y Underclock. `PServer.java` está adaptado de `PServerHostLauncher.kt` (ClusterTune 1.5.0), distribuido bajo licencia MIT. De ClusterTune proceden también el enfoque de limitar la CPU mediante PServer, el uso de solo lectura para el límite y los valores del nivel Profundo, equivalentes a los del perfil grande de Thor en ClusterTune.

El resto del código y los scripts son propios del proyecto. Los avisos de terceros están disponibles en [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) y dentro del APK.

Thor Guard es un proyecto independiente, no afiliado a AYN, distribuido bajo la [licencia MIT](LICENSE), sin garantía.
