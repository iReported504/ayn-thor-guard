<div align="center">

# Thor Guard

**Memory, CPU and audio management for AYN Thor.**  
**Control de memoria, CPU y audio para AYN Thor.**

[Download APK / Descargar APK](../../releases/latest) · [English](#english) · [Español](#espanol) · [MIT License](LICENSE)

`Android 13` · `Firmware 1.0.0.377 / 1.0.0.492` · `v1.1`

</div>

<a id="english"></a>

## English

Thor Guard is a utility for AYN Thor designed to improve the dual-screen experience. It protects visible applications from specific system-initiated closures, lets you cap the CPU's maximum frequency, and provides audio profiles for the built-in speakers.

All four features work independently. Enable only the ones you need.

Thor Guard brings the important features for dual-screen play together in a single app. Underclock is one of the four, and it is included so you do not need to install anything else. Already using [ClusterTune](https://github.com/AurelioB/ClusterTune)? You can keep it. It is a specialized underclocking app with an established track record. If ClusterTune is limiting the CPU, Thor Guard keeps its own Underclock off so the two do not interfere. Memory, Retention and Sound work just the same.

> [!IMPORTANT]
> **Thor Guard checks compatibility before applying any change.** It uses PServer, a service included in AYN's firmware that allows changes with elevated privileges. The application has been validated on the Thor Base, Pro and Max running Android 13 and firmware `1.0.0.377`, and on the Thor Base running firmware `1.0.0.492`. Read the [safety section](#safety).

| Top screen | Bottom screen |
| :---: | :---: |
| ![Thor Guard on the top screen](docs/main_top_en.png) | ![Thor Guard on the bottom screen](docs/main_bottom_en.png) |

**Contents:** [Features](#features) · [Compatibility](#compatibility) · [Installation](#installation) · [Safety](#safety) · [Recovery](#recovery) · [Technical details](#technical-details) · [Testing](#testing) · [Building](#building) · [Credits](#credits)

<a id="features"></a>

### 1. Features

| Feature | Description |
| :--- | :--- |
| **Memory** | Reduces visible application closures caused by Android's low-memory killer (`lmkd`). If memory is about to run out, it closes applications so the console does not freeze. |
| **Retention** | Protects visible applications on both screens from AYN's **Clean Memory** button. |
| **Underclock** | Caps the CPU's maximum frequency using preset levels or manual values. |
| **Sound** | Applies equalization and gain to the built-in speakers using the Intense and Soft profiles. |

<a id="memory-modes"></a>

#### Memory modes

With Memory enabled, Android will not close visible applications to free up memory. If memory is about to run out, Thor Guard does it instead. The close is immediate, like Android's own, and any unsaved progress is lost. Afterwards it tells you what it closed.

There are three modes. They differ in how much memory they let you use before closing anything:

| Mode | When it acts |
| :--- | :--- |
| **Normal** | When available memory stays below 1 GB for 3 seconds, or drops to 512 MB. |
| **Extra** | When available memory drops below 512 MB. |
| **No limit** | When available memory drops below 60 MB. |

**Normal** and **Extra** first close the application on the bottom screen and whatever just opened in the background. They close the one on top only if that is not enough. **No limit** closes everything on screen at once.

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
| AYN Thor Base | **Validated** — Android 13, firmware `1.0.0.377` and `1.0.0.492`. |
| AYN Thor Pro | `1.0.0.377`: **validated** · `1.0.0.492`: to be confirmed. Same processor and firmware as the Base. |
| AYN Thor Max | `1.0.0.377`: **validated** · `1.0.0.492`: to be confirmed. Same processor and firmware as the Base. |
| AYN Thor Lite | Unsupported; uses Snapdragon 865 and different firmware. |

If you have a Pro or a Max, the report created in **Help** helps to confirm how Thor Guard works on your console.

<a id="installation"></a>

### 3. Installation and usage

1. Download the APK from [Releases](../../releases/latest).
2. Install it on the console. If prompted by Android, allow installation from that source.
3. Open Thor Guard, select your language, and grant notification permission.
4. Enable the features you need **before launching your game or emulator**.

> [!WARNING]
> **Save your progress before enabling or disabling Memory.** The change may close applications running in the background.
>
> **[No limit](#memory-modes) is the riskiest mode.** Under heavy memory pressure, when a very demanding game fills the memory all at once, the console can freeze before Thor Guard acts and require a forced restart. It never happened in this mode during our tests, but that does not mean it cannot.

A silent notification shows the active features. After a reboot, they turn back on by themselves a few seconds after you unlock the console.

You can also manually add the **Thor Guard** tile to Android's Quick Settings panel. It controls Memory and Retention together.

The **Help** screen explains each feature, lets you change the language and makes a report with your console's data. You send the report yourself; the application has no Internet access.

To see which applications Thor Guard closed:

1. Open **Help** and scroll to the bottom.
2. Tap **Make report**. Nothing is sent.
3. Look under **Last closes**. It lists the five most recent ones, with the date, the application and how much memory was left.

<a id="safety"></a>

### 4. Safety and permissions

Thor Guard is designed to change reversible settings without altering files required to boot the console.

- **Firmware validation:** checks the Android and firmware versions. The compatibility lock cannot be bypassed through the application.
- **Integrity:** each feature checks the system files it uses. If a change is detected, activation is blocked and the affected file is identified. Memory verifies `lmkd` and its configuration file using SHA-256.
- **Normal shutdown:** removes changes during shutdown and reapplies them only after the next unlock and compatibility checks. With Retention enabled, the Clean Memory list may keep the applications that were on screen until that unlock.
- **Unexpected power loss:** Memory and Retention settings may persist until Thor Guard checks the system. CPU caps and the audio effect are removed on power-off.
- **Uninstallation or data clearing:** a helper process detects the operation and is designed to remove Thor Guard's changes.
- **Permissions:** start on boot, notifications, persistent notification handling, and audio settings modification. The app does not request Internet access.

> [!CAUTION]
> **Before installing an OTA firmware update**, uninstall Thor Guard and verify that its changes have been removed. Do not reinstall it until a version has been validated for the new firmware.
>
> If you update with something enabled to a firmware this version is not validated for, and that firmware still includes PServer, Thor Guard turns it off on boot and notifies you. It does not touch your games or data.
>
> AYN update path: **Settings → System → Odin FOTA** (the system update entry).

<a id="recovery"></a>

### 5. Recovery and troubleshooting

If a feature cannot be enabled, first check the firmware version and the application's compatibility messages.

To remove changes, disable the features in Thor Guard or uninstall the application. In version 1.1 uninstallation tests, cleanup took between 1 and 31 seconds; after uninstalling, wait one minute.

<details>
<summary><strong>Manual recovery through ADB (last resort)</strong></summary>

Use this procedure only if Thor Guard cannot be opened and settings remain applied, for example after unexpected power loss. These commands were run on both validated firmware versions; do not assume they are valid for other versions.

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

   The first command should return empty values (`[]`) or no output; the second should return `null`. On firmware `1.0.0.492` a line with `thrashing_limit_critical` is normal: it does not belong to Thor Guard.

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

For `lmkd` to read these values, Thor Guard also changes `kill_timeout_ms` from 100 to 101, the setting that triggers the reload. On firmware `1.0.0.492` it writes the same two values directly to the system properties `lmkd` reads and asks it to reload them; `kill_timeout_ms` is not used there.

On the analyzed firmware, this configuration restricts `lmkd` terminations to processes with an `oom_score_adj` of 201 or higher. Visible applications have values of 200 or lower. It does not disable the kernel's out-of-memory termination mechanism.

Since version 1.1, while Memory is enabled, two small processes watch the memory that is left (free swap plus the RAM that can still be used) and act when it falls below the line of the [selected mode](#memory-modes).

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

Thor Guard has been tested on an AYN Thor Base running both validated firmware versions. Testing covered all four features, closing applications before memory runs out, protection of apps on both screens from Clean Memory, settings restoration, behavior during reboots, app updates, and uninstallation, and the manual ADB recovery procedure.

With Memory and Retention enabled and memory to spare, Thor Guard uses about 0.3% of one CPU core. When memory is almost full it checks more often and uses about 4% of one core. With everything disabled it uses no CPU. Initial Underclock tests show lower temperatures with lower frequency caps, although the impact depends on the game and workload.

In one night in standby with everything enabled (firmware `1.0.0.377`, 9 hours 49 minutes), the battery went from 100% to 99% and nothing was closed. Extended gaming sessions remain unverified.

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

Thor Guard unifica en una sola aplicación las funciones importantes para jugar con dos pantallas. Underclock es una de las cuatro, y viene incluida para que no necesites instalar nada más. ¿Ya utilizas [ClusterTune](https://github.com/AurelioB/ClusterTune)? Puedes conservarlo. Es una aplicación especializada en underclock que ya tiene trayectoria. Si ClusterTune está limitando la CPU, Thor Guard deja apagado su propio Underclock para no interferir. Memoria, Retención y Sonido funcionan igual.

> [!IMPORTANT]
> **Thor Guard comprueba la compatibilidad antes de aplicar cualquier cambio.** Utiliza PServer, un servicio incluido en el firmware de AYN que permite realizar cambios con privilegios elevados. La aplicación está validada en la Thor Base, Pro y Max con Android 13 y firmware `1.0.0.377`, y en la Thor Base con el firmware `1.0.0.492`. Lee la sección de [seguridad](#seguridad).

| Pantalla superior | Pantalla inferior |
| :---: | :---: |
| ![Thor Guard en la pantalla superior](docs/main_top_es.png) | ![Thor Guard en la pantalla inferior](docs/main_bottom_es.png) |

**Contenido:** [Funciones](#funciones) · [Compatibilidad](#compatibilidad) · [Instalación](#instalacion) · [Seguridad](#seguridad) · [Recuperación](#recuperacion) · [Detalles técnicos](#detalles-tecnicos) · [Pruebas](#pruebas) · [Compilación](#compilacion) · [Créditos](#creditos)

<a id="funciones"></a>

### 1. Funciones

| Función | Descripción |
| :--- | :--- |
| **Memoria** | Reduce los cierres de aplicaciones visibles provocados por el gestor de memoria de Android (`lmkd`). Si la memoria está a punto de agotarse, cierra aplicaciones para que la consola no se congele. |
| **Retención** | Protege las aplicaciones visibles en ambas pantallas frente al botón **Clean Memory** de AYN. |
| **Underclock** | Limita la frecuencia máxima de la CPU mediante niveles predefinidos o valores manuales. |
| **Sonido** | Aplica ecualización y ganancia a los altavoces integrados mediante los perfiles Intenso y Suave. |

<a id="modos-de-memoria"></a>

#### Modos de Memoria

Con Memoria activada, Android no cerrará las aplicaciones visibles para liberar memoria. Si la memoria está a punto de agotarse, lo hace Thor Guard. El cierre es inmediato, como los de Android, y se pierde lo que no hayas guardado. Después te avisa de lo que cerró.

Hay tres modos. Se diferencian en cuánta memoria dejan usar antes de cerrar algo:

| Modo | Cuándo actúa |
| :--- | :--- |
| **Normal** | Cuando queda menos de 1 GB de memoria disponible durante 3 segundos, o baja a 512 MB. |
| **Extra** | Cuando quedan menos de 512 MB disponibles. |
| **Sin límite** | Cuando quedan menos de 60 MB disponibles. |

**Normal** y **Extra** cierran primero la aplicación de la pantalla inferior y lo que se acaba de abrir en segundo plano. La de la superior, solo si no basta. **Sin límite** cierra a la vez todo lo que hay en pantalla.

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
| AYN Thor Base | **Validado** — Android 13, firmware `1.0.0.377` y `1.0.0.492`. |
| AYN Thor Pro | `1.0.0.377`: **validado** · `1.0.0.492`: por confirmar. Mismo procesador y firmware que la Base. |
| AYN Thor Max | `1.0.0.377`: **validado** · `1.0.0.492`: por confirmar. Mismo procesador y firmware que la Base. |
| AYN Thor Lite | No compatible; utiliza Snapdragon 865 y un firmware diferente. |

Si tienes una Pro o una Max, el informe que se crea en **Ayuda** ayuda a confirmar cómo funciona Thor Guard en tu consola.

<a id="instalacion"></a>

### 3. Instalación y uso

1. Descarga el APK desde [Releases](../../releases/latest).
2. Instálalo en la consola. Si Android lo solicita, autoriza la instalación desde esa fuente.
3. Abre Thor Guard, selecciona el idioma y concede el permiso de notificaciones.
4. Activa las funciones que necesites **antes de iniciar el juego o emulador**.

> [!WARNING]
> **Guarda tu progreso antes de activar o desactivar Memoria.** El cambio puede cerrar aplicaciones que estén en segundo plano.
>
> **[Sin límite](#modos-de-memoria) es el modo con más riesgo.** En episodios fuertes, cuando un juego muy pesado llena la memoria de golpe, la consola puede congelarse antes de que Thor Guard actúe y necesitar un reinicio forzado. En nuestras pruebas en este modo nunca pasó, pero eso no significa que no pueda pasar.

Una notificación silenciosa muestra las funciones activas. Al reiniciar, se vuelven a activar solas unos segundos después de desbloquear la consola.

También puedes añadir manualmente el mosaico **Thor Guard** al panel de ajustes rápidos de Android. Este controla Memoria y Retención de forma conjunta.

La pantalla **Ayuda** explica cada función, permite cambiar el idioma y crea un informe con los datos de tu consola. El informe lo envías tú; la aplicación no tiene acceso a Internet.

Para ver qué aplicaciones cerró Thor Guard:

1. Abre **Ayuda** y baja hasta el final.
2. Pulsa **Crear informe**. No se envía nada.
3. Mira en **Últimos cierres**. Salen los cinco más recientes, con la fecha, la aplicación y cuánta memoria quedaba.

<a id="seguridad"></a>

### 4. Seguridad y permisos

Thor Guard está diseñado para modificar ajustes reversibles, sin alterar archivos necesarios para el arranque de la consola.

- **Validación del firmware:** comprueba la versión de Android y el firmware. No admite saltarse el bloqueo de compatibilidad.
- **Integridad:** cada función comprueba los archivos del sistema que utiliza. Si detecta una modificación, impide su activación e informa del archivo afectado. Memoria verifica `lmkd` y su archivo de configuración mediante SHA-256.
- **Apagado normal:** retira los cambios durante el apagado y solo los reaplica después del desbloqueo y las comprobaciones del siguiente arranque. Con Retención activada, la lista de Clean Memory puede conservar las aplicaciones que estaban en pantalla hasta ese desbloqueo.
- **Apagado inesperado:** los ajustes de Memoria y Retención pueden permanecer hasta que Thor Guard revise el sistema. Los límites de CPU y el efecto de audio se eliminan al apagar.
- **Desinstalación o borrado de datos:** un proceso auxiliar detecta la operación y está diseñado para retirar los cambios de la aplicación.
- **Permisos:** inicio con el dispositivo, notificaciones, mantenimiento del aviso persistente y modificación de ajustes de audio. No solicita acceso a Internet.

> [!CAUTION]
> **Antes de actualizar el firmware por OTA**, desinstala Thor Guard y verifica que sus cambios se hayan retirado. No vuelvas a instalarlo hasta que exista una versión validada para el nuevo firmware.
>
> Si actualizas con algo activado a un firmware para el que esta versión no está validada, y ese firmware conserva PServer, Thor Guard lo desactiva al arrancar y te avisa. No toca tus juegos ni tus datos.
>
> Ruta de actualización de AYN: **Configuración → Sistema → Actualización del sistema**.

<a id="recuperacion"></a>

### 5. Recuperación y solución de problemas

Si una función no se activa, comprueba primero la versión del firmware y los mensajes de compatibilidad de la aplicación.

Si necesitas retirar los cambios, desactiva las funciones desde Thor Guard o desinstala la aplicación. En las pruebas de desinstalación de la versión 1.1, la limpieza tardó entre 1 y 31 segundos; después de desinstalar, espera un minuto.

<details>
<summary><strong>Recuperación manual mediante ADB (último recurso)</strong></summary>

Utiliza este procedimiento únicamente si Thor Guard no puede abrirse y quedan ajustes aplicados, por ejemplo, tras un apagado inesperado. Las órdenes se ejecutaron en los dos firmwares validados; no deben asumirse válidas para otras versiones.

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

   La primera orden debe devolver valores vacíos (`[]`) o ninguna salida; la segunda debe devolver `null`. En el firmware `1.0.0.492` es normal una línea con `thrashing_limit_critical`: no pertenece a Thor Guard.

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

Para que `lmkd` lea estos valores, Thor Guard cambia también `kill_timeout_ms` de 100 a 101: es el ajuste que provoca la recarga. En el firmware `1.0.0.492` escribe esos mismos dos valores directamente en las propiedades del sistema que lee `lmkd` y le pide que las recargue; ahí no se utiliza `kill_timeout_ms`.

En el firmware analizado, esta configuración restringe las terminaciones de `lmkd` a procesos con `oom_score_adj` igual o superior a 201. Las aplicaciones visibles tienen valores de 200 o inferiores. No desactiva el mecanismo de terminación por falta de memoria del kernel.

Desde la versión 1.1, mientras Memoria está activada, dos procesos pequeños vigilan la memoria que queda (swap libre más la RAM que todavía se puede usar) y actúan cuando baja de la línea del [modo elegido](#modos-de-memoria).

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

Thor Guard se ha probado en una AYN Thor Base con los dos firmwares validados. Se ha comprobado el funcionamiento de las cuatro funciones, el cierre de aplicaciones antes de que se agote la memoria, la protección de aplicaciones en ambas pantallas frente a Clean Memory, la restauración de ajustes, el comportamiento durante reinicios, actualizaciones de la app y desinstalaciones, y el procedimiento de recuperación mediante ADB.

Con Memoria y Retención activadas y memoria de sobra, Thor Guard utiliza alrededor del 0,3 % de un núcleo de la CPU. Cuando la memoria está casi llena revisa más seguido y utiliza alrededor del 4 % de un núcleo. Con todo desactivado no consume CPU. Las pruebas iniciales de Underclock muestran una reducción de temperatura al aplicar límites más bajos, aunque su impacto depende del juego y de la carga de trabajo.

En una noche en reposo con todo activado (firmware `1.0.0.377`, 9 horas y 49 minutos), la batería bajó del 100 % al 99 % y no se cerró nada. Las sesiones de juego prolongadas siguen pendientes de validación.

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
