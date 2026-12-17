# Notas de bring-up — LG L3 E400 (e0, MSM7x27A), CM7

Estado al 2026-10-28. Basado en pruebas reales en el dispositivo (E400g, stock V10c
2.3.6 de origen). Complementa el README (lista de pruebas).

## 1. Compilar

Contenedor `cm7-builder` en **Docker Engine** (no Docker Desktop: la VM de Desktop
tiene solo ~11 GB y un bind mount lento). Desde la raíz del árbol:

```
bash device/lge/e400/patches/apply-patches.sh        # árbol limpio -> parches del E400
sg docker -c "docker --context default exec cm7-builder bash -lc '
  cd ~/cm7 && export USER=builder BUILD_NUMBER=userdebug.builder USE_CCACHE=1 \
       CCACHE_DIR=/home/builder/.ccache
  . build/envsetup.sh && lunch cyanogen_e400-userdebug && make -j8 bacon'"
```

- **No usar `breakfast`**: `roomservice` crea `.repo/local_manifests/roomservice.xml` y
  apunta `device/lge/e400` al repo de CyanogenMod (un `repo sync` lo pisaría).
- `USER` y `BUILD_NUMBER` hacen falta: sin ellos el zip se llama `...-eng..zip` y
  `vendor/cyanogen/tools/squisher` busca `...-userdebug..zip` y falla al final.
- Si una librería cambia de origen (fuente -> blob) hay que borrar la copia vieja en
  `out/target/product/e400/{system/lib,obj/lib,symbols/system/lib}`: `make` no
  reemplaza un archivo más nuevo que su fuente.

## 2. Flashear

- TWRP 4.4.4. El zip va a `/emmc` (en recovery `/sdcard` es RAM).
- **No encadenar `twrp wipe ...` justo después de `twrp install ...`**: TWRP responde
  `Another threaded action is already running` y los wipes no corren.
- Para probar cambios de librerías es más rápido `adb push` + reiniciar `mediaserver`
  o el framework que flashear el zip completo (~3 min).
- Los dumps de pantalla (`/dev/graphics/fb0`) pesan ~30 MB por serie; `/data` tiene
  160 MB, no dejarlos acumular.

## 3. Cambios fuera de este repo

Viven en `patches/` y se aplican con `apply-patches.sh` (como el Y210):

| Parche | Para qué |
|---|---|
| `frameworks_base_camera.patch` | gancho genérico `BOARD_CAMERA_CLIENT_EXTRA_SRC` en `libs/camera/Android.mk`; las 20 constantes de `CameraParameters` que importa el HAL del stock viven en `libcamera_compat/` |
| `frameworks_base_surfaceflinger_fb_stride.patch` | capturas del framebuffer con el stride real (rayas al rotar) |
| `system_core_property_service.patch` | `init`: permite `persist.service.bt.*` al usuario bluetooth (dirección BT persistente) |
| `frameworks_base_wifi_statetracker.patch` | no bajar `wlan0` al desconectar y subirla antes de escanear |
| `external_wpa_supplicant_8_e400.patch` | stub `wpa_ctrl_cleanup()` + `SIOCSIWFREQ` no fatal (driver Libra) |
| `packages_apps_FileManager_proguard.patch` | ProGuard de userdebug aborta por `android.support.v2` |
| `vendor_cyanogen_cyanogen_e400.mk` | una línea que incluye `device/lge/e400/cyanogen_e400.mk`: `CM_BUILD` fuerza `vendor/cyanogen/products/cyanogen_<dev>.mk` |

Lo que **ya no necesita parche** porque vive en el dispositivo: el producto
(`cyanogen_e400.mk`) y `get_rfc3526_prime_1536` para `wpa_supplicant`
(`wpa_supplicant_8_lib/bn_const_compat.c`).

`vendor/lge/e400/e400-vendor-blobs.mk` (repo de blobs) necesita estas líneas:

```
vendor/lge/e400/proprietary/lib/libcamera.so:system/lib/libcamera.e400.so
vendor/lge/e400/proprietary/lib/libOmxCore.so:system/lib/libOmxCore.so
vendor/lge/e400/proprietary/lib/libmm-omxcore.so:system/lib/libmm-omxcore.so
```

## 4. Problemas resueltos y su causa

| Síntoma | Causa | Arreglo |
|---|---|---|
| `mediaserver` caía al escanear/reproducir video | faltaban `libOmxCore.so` y `libmm-omxcore.so`; `OMXMaster.cpp:92 err != OMX_ErrorNoMore` | blobs añadidos |
| ROM lenta, CPU al 90 % | `qmiproxy` en bucle: no existía `/data/radio` porque `init.e0.rc` usaba `on post-fs-data`, que **el init de GB no dispara** | `on post-fs` (como el stock) |
| Wi-Fi lista redes pero no asocia | el driver Libra devuelve `EOPNOTSUPP` a `SIOCSIWFREQ` y `wpa_supplicant_8` lo trataba como fatal | no fatal |
| Cámara: `mediaserver` SIGSEGV | el HAL fuente exigía `mmcamera_camframe_callback`, que `liboemcamera.so` de LG no exporta | wrapper sobre el HAL del stock |
| Carga con el teléfono apagado no funciona | el `chargerlogo` del árbol (84 664 B, de otro kernel de LG: usa `/sys/module/pm2/parameters/hidden_resetting` y `/data/nv/FRStatus.txt`) **terminaba en segfault** (`exit=139`) al ejecutarlo; sus imágenes también eran de otro juego (fotogramas de pantalla completa en vez de recortes) | `chargerlogo` e imágenes del stock V10c (el binario del stock corre su bucle de animación sin fallar) y `exec /sbin/chargerlogo` como en el stock |
| La GPU Adreno no se usaba (todo el render por software); SurfaceFlinger cargaba `libEGL_adreno200` pero ningún proceso abría `/dev/kgsl-3d0` | `/dev/kgsl-3d0` quedaba `0600 root:root`. `ueventd` busca `/ueventd.<primera palabra de cpuinfo Hardware>.rc` y aquí `Hardware: LGE MSM7x25a E0EU` da `ueventd.lge.rc`, así que **`ueventd.e0.rc` no se carga nunca** (sus 154 reglas son inertes). El stock lo evita poniendo todo en su `ueventd.rc` | `chmod 0666 /dev/kgsl-3d0` en `on boot` de `init.e0.rc` (el modo del stock). Verificado: `system_server` abre `kgsl` desde el arranque, UI y Cámara bien, sin errores en `logcat`/`dmesg` |
| Bluetooth cambia de dirección en cada arranque (26 carpetas en `/data/misc/bluetoothd`) y se pierden los emparejamientos | el `init` de CM7 no deja al usuario `bluetooth` escribir `persist.service.bt.*` (`dmesg`: `sys_prop: permission denied uid:1002 name:persist.service.bt.bdaddr`); el del stock sí tiene esa regla. `hci_qcomm_init` genera una dirección aleatoria cada vez | `patches/system_core_property_service.patch`: añade `persist.service.bt.` para `AID_BLUETOOTH`. Verificado: misma dirección tras dos reinicios |
| Wi-Fi no detecta ninguna red tras desconectar/olvidar una red (`wlan0` se cae cada ~5 s) | `WifiStateTracker` llama a `NetworkUtils.disableInterface()` al pasar a DISCONNECTED y nadie la vuelve a subir: los escaneos corren con la interfaz abajo (`wifi doCommand: ret=-1` cada 6 s). El log lo delata: `WifiStateTracker: Disabling interface` justo tras `Scan requested` | `patches/frameworks_base_wifi_statetracker.patch` (el mismo del Y220): no bajar la interfaz y subirla antes de escanear |
| Rayas horizontales ~0,4 s al rotar con el sensor | `SurfaceFlinger::directCaptureScreenImplLocked` (y el efecto de apagado) copian el framebuffer suponiendo filas de `xres*bpp` = 480 B, pero el stride real del msm_fb es 512 B; la captura que usa la animación de rotación salía desplazada 32 B por fila | `patches/frameworks_base_surfaceflinger_fb_stride.patch`: usa `line_length` |
| Pantalla verde ~0,3 s al abrir Cámara; `mdp_ppp: invalid image` | **el kernel del árbol** (`#2 Oct 8 2012`, "Manhattan") | kernel del stock V10c (`#1 Aug 8 2012`) |

### Cámara (sensor `hi351`)

`libcamera/E400CameraWrapper.cpp` es el `libcamera.so`; carga el HAL del stock como
`libcamera.e400.so` y llama a cada método por el slot real de su vtable (CM7 y el
blob difieren: `getShutterSound` = 4, `getBufferInfo` = 10, `encodeData` = 11,
`takePicture` sin argumentos). Trampas:

1. El linker de Gingerbread resuelve los símbolos de un `dlopen` solo en las
   dependencias del propio blob, por eso las constantes de `CameraParameters` deben
   estar en `libcamera_client` (parche) y no en el wrapper.
2. El `CameraInfo` del blob es `{facing, modos, orientation}` (12 bytes) y el de CM7
   mide 8: el wrapper usa un buffer propio. Sin esto desborda y la app falla en
   `setDisplayOrientation`.
3. `HAL_openCameraHardware(id, mode)`: el blob rechaza `mode` 0; se pasa 1 (2D).

Validado: preview, foto 2048x1536, video MPEG-4 640x480 con encoder de hardware.
En poca luz el sensor baja a ~5-8 fps (el HAL
solo acepta el rango `5000,30000`).

### Kernel

`kernel` es el `zImage` del stock V10c, extraído de
`boot.emmc.win` del backup de TWRP del stock
(`/mnt/fuentes/backups/lg-e400g-healthy-stock-20261027/`). Con él, 3 corridas de
apertura de Cámara dieron 0 cuadros verdes y 0 errores `mdp_ppp` (con el anterior:
10 cuadros verdes y errores del MDP en cada rotación).

## 5. Comparación con el stock (V10c)

- Blobs gráficos (Adreno, `gralloc.msm7k`, `copybit.msm7k`, `egl.cfg`): idénticos.
- `libsurfaceflinger.so` del stock es una variante CAF de Qualcomm (bypass, overlay,
  composición MDP) y **no es compatible con el CM7** (`libsystem_server` no enlaza).
- `libpixelflinger` del stock trae `rotate90CW_4x4_16v6` (rotación 90° NEON); el de CM7 no.
- Stock: `debug.composition.7x27A.type=gpu`. `debug.composition.type=mdp` de nuestro
  `system.prop` no lo lee nada en CM7 (herencia de CM9).

## 6. Problemas abiertos

- ~~Rayas horizontales al rotar con el sensor~~: **resuelto** con el parche de stride de SurfaceFlinger (0 cuadros con rayas de 320 grabados, antes 87-97). Diagnóstico: `strace` de `system_server` mostró un `open` + `FBIOGET_VSCREENINFO` por cada rotación (la captura directa) y las rayas tenían la firma de un desplazamiento de 32 B por fila (suave por fila, discontinuo entre filas). `copybit` no tenía nada que ver.
  **Las librerías de framework del stock no se pueden intercambiar** con las de CM7 (`libsurfaceflinger`, `libGLES_android`, `libpixelflinger`): el framework cae (pantalla blanca y luego negra). Si pasa, recuperar con `adb root`, no con `su`.
- **`ueventd.e0.rc` no se carga** (ver la fila de la GPU). No basta con renombrarlo a
  `ueventd.lge.rc`: seis reglas difieren del stock y alguna rompería el RPC, p. ej.
  `/dev/oncrpc/*` está en `root:qcom_oncrpc` y el stock tiene `system:qcom_oncrpc`
  (hoy los nodos son `root:system` y `system_server` entra por ese grupo). Además hay
  `kgsl-3d0`/`msm_hw3dc` (`system:graphics` frente a `root:root`), `msm_camera/*` y
  `video*` (`camera` frente a `system`) y `tun`. Antes de activarlo: corregir esas seis
  al valor del stock y probar RPC, cámara, audio y Bluetooth. Mientras tanto, lo que
  haga falta se arregla con `chmod`/`chown` en `init.e0.rc`.
- Vibración y modo avión: confirmados por el usuario (2026-10-29), funcionan.
- Animación de rotación "fea": era lo mismo que las rayas. **Confirmado por el usuario (2026-10-29): la rotación ya funciona bien en nuestra ROM.**
- Video con poca luz: bajo fps y borroso. **Es el comportamiento del stock** (2026-10-29: 3 clips del stock, 640x480 MPEG-4 SP + AMR-NB, ~7.9 fps constantes en luz tenue, cuadro oscuro y con ruido): limite del sensor, no es bug de nuestra ROM.
- Tras el cambio de kernel, verificado a mano: touch, audio, Bluetooth, rotación y
  carga con el teléfono apagado OK. Sin probar: vibración, sensores y modo avión.

### Hardware que declara el sistema

`e400.mk` instala los mismos `/etc/permissions/*.xml` que el stock V10c (más
`android.software.sip.voip`, propio de CM7). Antes declaraba flash,
cámara frontal, giroscopio y sensor de luz, que el teléfono **no
tiene** (el HAL dice `flash not supported`, solo hay la
cámara 0, y los sensores son `bma250`, `bmm050` y `proximity`), y no declaraba cámara,
acelerómetro, touch, ubicación ni Bluetooth. Declarar de más hace que las apps pidan
funciones que no existen. Para comparar: `comm` de `ls /etc/permissions` del stock
contra el de la imagen.

## 7. Cómo diagnosticar gráficos desde adb

```
# 24+ cuadros del framebuffer (RGB565, 240x320, stride 512, 3 páginas; pan = y)
dd if=/dev/graphics/fb0 of=f$i.raw bs=512 skip=$(cut -d, -f2 /sys/class/graphics/fb0/pan) count=320
dmesg | grep mdp_ppp            # blits rechazados por el MDP
dumpsys SurfaceFlinger          # capas, formatos y stride
```

Un valor de píxel constante `0x07E0` en toda la pantalla es el verde puro.

## 8. Auditoría del árbol (2026-10-28)

Se quitó lo que no se compila, no se instala o nadie lee. Verificado con una
compilación completa y comparando el md5 de los 673 archivos de `system` y los 26
del ramdisk contra el build anterior: solo cambian `init.e0.rc` y `build.prop`
(los `.jar` se reempaquetan con otra fecha).

| Quitado | Por qué |
|---|---|
| `libcamera/QualcommCameraHardware.*`, `msm_camera.h`, `include/mm-camera`, `include/mm-still` | HAL de cámara fuente ya sin uso (~350 llamadas de log) |
| `libgralloc/`, `libcopybit/` | definen `gralloc.e400`/`copybit.e400`, que no se compilan; se usan los blobs `*.msm7k` |
| `configs/` `e0_keypad.kl`, `touch_mcs8000.kl/.idc`, `7k_handset.kl`, `7x27a_kp.kcm.bin`, `qwerty.idc/.kcm.bin`, `nfcee_access.xml`; `prebuilt/scsi_wait_scan.ko` | ningún `.mk` los instala; herencia de CM9. El stock tampoco instala `e0_keypad.kl` ni `touch_mcs8000.kl` |
| `libmm-omxcore`, `libOmxCore` en `PRODUCT_PACKAGES` | no hay módulos con ese nombre; vienen como blobs |
| 10 propiedades de `system.prop` | sin lector en CM7, en los blobs de LG ni en el stock |
| 6 comandos repetidos de `init.e0.rc` | `mkdir` de `init` solo hace `chown` si crea el directorio |

Se dejó a propósito: `UsbController.cpp` (lo usa `BOARD_CUSTOM_USB_CONTROLLER`),
`include/linux/msm_mdp.h` y `include/camera/CameraParameters.h`
(`TARGET_SPECIFIC_HEADER_PATH`), `setprop wifi.interface` (está en dos secciones
distintas) y el segundo `mkdir /data/misc/gpsone_d` (otro propietario; nunca llega a
aplicarse, pero no es un duplicado exacto, conviene decidir cuál es el correcto).

Trampas del build que salieron al verificarlo:

- `build.prop` no se regenera al cambiar `system.prop`: borrar
  `out/target/product/e400/system/build.prop` antes de compilar.
- Si cambia la lista de fuentes de una librería (p. ej. `libcrypto`), `make` no la
  relinkea: borrar `obj/.../LINKED/<lib>.so`, `obj/lib/<lib>.so`, `system/lib/<lib>.so`.
- Ruido de log: el stock es más ruidoso que el CM7 (1 942 contra 1 543 líneas en el
  arranque). Lo que más sobra en CM7 es `ONCRPC` (blob de Qualcomm, sin interruptor).

### Carga con el teléfono apagado

`init` ejecuta `/sbin/chargerlogo` en `on boot-pause`, que se dispara cuando el
bootloader pasa `lge.reboot=pwroff` en la línea de comandos
(`CHARGERMODE_CMDLINE_NAME/VALUE` en `BoardConfig.mk`). Los archivos de
`chargemode/` son los del stock V10c (kernel `#1 Aug 8 2012`). Probar el binario sin
apagar el teléfono: `adb root; /sbin/chargerlogo` y mirar su salida (el stock imprime
`write fb success` / `fb_update success`; un segfault es `exit=139`). **Verificado por el usuario**: con el teléfono apagado y el cargador conectado se muestra
la animación de carga (el bootloader pasa `lge.reboot=pwroff`).


## FM (2026-10-28)

Estado: funciona (sintoniza, suena por los audifonos, se apaga y enciende sin colgarse).
Requiere el kernel parcheado (`kernel`, generado con `tools/patch_kernel_fm.py`).

- Chip: Bahama/WCN2243, Chip ID 0x4020205 (= `hw.fm.version=67240453`, igual que el Y210).
  `fm_qsoc_patches 67240453 0` (y `3 true`) terminan en exit 0 con los blobs del stock.
- Stack: el mismo del Y210 (JNI qcom, `fmradio` Java, app FM, `fminit`), en `patches/`.
  `fminit` carga el firmware y mantiene `/dev/radio0` abierto (el driver lo borra en cada open).
- libaudio: `setFmOnOff` abre `/dev/msm_fm` + AUDIO_START (como `enableFM` del stock),
  `mic_mute=0` al enrutar FM, `setFmVolume` por `SND_SET_VOLUME` (el ioctl
  `SND_SET_FM_RADIO_VOLUME` no existe en este kernel), y `BTFMPinSwitching`
  (`/dev/i2c-1`, esclavo 0x0c) tras el RPC, como el stock ("switch to FM mode").
- Trampas encontradas: `make` no detecta cambios de CFLAGS; al activar `-DHAVE_FM_RADIO`
  hay que borrar los `.o` que incluyen `IAudioFlinger.h`/`AudioSystem.h` **y**
  `libandroid_runtime/AndroidRuntime.o`, o el JNI de FM nunca se registra.
- `debug.composition.type=mdp` en system.prop NO es inerte: sin ella el gralloc del stock
  reserva todo por ashmem con MAP_LOCKED (EAGAIN, memlock 64 KB) y solo se dibuja la
  status bar. El build.prop del equipo no la habia perdido hasta regenerarlo.
- HeadsetObserver leia el estado inicial de /sys/class/switch/h2w (siempre 0) y no de
  h2w_headset: audifonos ya conectados al arrancar no se detectaban (parche
  frameworks_base_headset_initial_state.patch). Ademas la app FM deja
  FORCE_SPEAKER para MEDIA si se cuelga: la musica sale por el altavoz hasta reiniciar
  mediaserver (`dumpsys media.audio_policy` -> "Force use for media").
- libaudio no podia abrir /dev/i2c-1 (root 0600): init.e0.rc ahora lo deja system:audio 0660.
- **Cuelgue al apagar/encender (kernel):** `tavarua_handle_interrupts` toma `radio->lock` y,
  con el bit ERROR (`INTSTAT3 & 0x80`, que el chip levanta tras cada `tavarua_start <2>`),
  llama a `sync_read_xfr(ERROR_CODE)` (bloque de depuracion `FM_DEBUG` compilado en el stock
  V10c); `sync_read_xfr` -> `xfr_intf_own` vuelve a tomar el mismo lock: el worker se
  bloquea contra si mismo y toda ioctl posterior queda en estado D hasta reiniciar.
  Visto en `/proc/<pid>/stack`: `xfr_intf_own <- sync_read_xfr <- tavarua_handle_interrupts`.
  Parche (`tools/patch_kernel_fm.py`, un solo `bge` -> `b` en 0xc030bd5c) sobre el zImage
  stock; el gzip recomprimido mide lo mismo, asi que el resto del zImage no cambia.
  Verificado: 3 ciclos apagar/encender, el bit ERROR sale cada vez y ya no hay tareas en D.
  El fuente del kernel (CM9, `kernel/lge/e400`) tiene el mismo bloque.
- **Audio:** hacia falta la configuracion analogica del DAC (`fm_qsoc_patches <ver> 3 true`,
  paso `config_dac` de `init.qcom.fm.sh`; el stock declara `ro.fm.analogpath.supported=true`).
  libaudio la ejecuta al pasar a FM_HEADSET/FM_SPEAKER (`run_fm_analog_dac_config`), despues
  del cambio de pines y de la habilitacion de la ruta, y fija el volumen (ultimo nivel o 1)
  antes de abrirla para evitar un golpe a volumen alto.
- Volumen (EN CURSO, sin cerrar): en FM no hay mezclador de AudioFlinger, asi que el unico
  control es el nivel del DSP (`SND_SET_VOLUME`, metodo VOICE); el chip no tiene volumen
  propio (V4L2_CID_AUDIO_VOLUME es un no-op en el driver). En musica el DSP queda fijo en
  `ceil(v*7)` (0-7, `setMasterVolume`) y el volumen lo hace el software.
  Historial: con escala 0-5 cada nivel agrupaba 3 teclas y el salto al cruzar un limite se
  sentia como bajar de 10 a 5 (el volumen de pantalla no lo reflejaba); con 0-7 (`vol = pct*7/100`,
  minimo 1) el log sale parejo pero el usuario lo oyo **mas bajo** que con 0-5, es decir
  los niveles 6-7 podrian no ser mas fuertes que el 5 (el rpc no devuelve error).
  El override temporal `debug.fm.vol` (TEMP-TEST) ya se quito de `setFmVolume`
  (zip del 2026-10-28 12:14, md5 a0010139...). Queda la escala 0-7 sin afinar.
  **Causa hallada (2026-10-29, log del stock):** el stock SI tiene `setFmVolume` y usa la escala
  **0-15**: cada tecla del FM loguea `setFmVolume(n/15)` -> `rpc_snd_set_volume(32, 0, n)`, n=0..15
  (pasos uniformes). Nosotros topabamos en 7, por eso el maximo sonaba bajo y los pasos eran
  distintos. Cambiado a `vol = (volPct*15+50)/100` (0-15). **Probado por el usuario (2026-10-29): el volumen del FM por audifonos funciona como en el stock. CERRADO.**
  El stock no tiene `setFmVolume`; su AudioService/libaudiopolicy tienen los mismos pasos y la
  misma curva `computeVolume` que nuestra ROM (musica 15, FM 15, llamada 5, resto 7).
- Verificacion de los fixes de FM (2026-10-28): kernel parcheado flasheado en mmcblk0p9
  (backup `~/boot_backup_e400_2026-10-28.img`), 3 ciclos apagar/encender sin tareas en D.

## Telefonia / SIM (2026-10-28)

- Los blobs del repo vendor eran de otro firmware: `libril-qc-1.so`, `libril-qc-qmi-1.so` y
  `libnv.so` (mismo tamano, contenido distinto) no coincidian con el stock V10c. Con los del
  stock el registro paso de 3 (denegado) a 2 (buscando). Las copias de antes estan en el
  scratchpad de la sesion; el resto de los 94 blobs de vendor coincide con el stock.
- `ro.telephony.ril_class=LGEQualcommUiccRIL` no existia: PhoneFactory solo conoce palabras
  clave, asi que caia en el RIL generico. Ahora `ril/telephony/.../LGEQualcommUiccRIL.java`
  (inyectada con FRAMEWORKS_BASE_SUBDIRS) extiende QualcommNoSimReadyRIL y lee el estado de
  la tarjeta como el framework del stock: tres indices de suscripcion (gsm, cdma, ims) antes
  de numApplications; envia el AID en iccIO/getIMSI/facility lock (igual que el Y210).
- Con una SIM de otro operador el modem informa USIM en `SUBSCRIPTION_PERSO /
  PERSOSUBSTATE_SIM_NETWORK`: el equipo (e0_mov_la, Movistar) esta bloqueado por red y
  pide codigo de desbloqueo.
- `Unrecognized unsol response: 1037` sigue apareciendo (inofensivo).

### Estado de la SIM (2026-10-28, pendiente de otra SIM Movistar)

- SIM Claro en el equipo Movistar (`e0_mov_la`): bloqueo de red (`SUBSCRIPTION_PERSO /
  SIM_NETWORK`); hace falta el codigo de desbloqueo de Movistar, igual que en el stock.
- SIM Movistar del usuario (ICCID 8951061021719987081, red 71606): `READY` -> `LOADED`, IMSI
  leido (el AID en iccIO/getIMSI funciona), pero `REGISTRATION_STATE {3}` (denegado) y
  `GPRS {2}`, con senal CSQ 7 y seleccion automatica. Posiblemente la SIM esta suspendida o
  sin activar en Movistar (el usuario sospecha que esta bloqueada).
- Por hacer: probar con otra SIM Movistar activa; si tambien se deniega, hacer busqueda manual
  de redes (Ajustes > Operadores de red), probarla en otro telefono y revisar IMEI/NV (libnv).
- Sin validar aun: llamadas, SMS y datos (rmnet0/netmgrd/qmuxd).

### Insercion de SIM en caliente (2026-10-29)

- Al insertar la SIM con el telefono encendido, el libril del stock reporta un instante
  `CARDSTATE_PRESENT apps=1 gsmIdx=-1 app0 state=APPSTATE_DETECTED`. `QualcommNoSimReadyRIL.IccHandler`
  hace `getApplication(-1)` sin comprobar: `FATAL EXCEPTION: IccHandler` (ArrayIndexOutOfBounds) y el
  hilo muere, asi que despues no detecta mas cambios de SIM hasta reiniciar.
- Arreglo en `ril/.../LGEQualcommUiccRIL.responseIccCardStatus`: si el indice de suscripcion es
  invalido y hay apps, se devuelve la tarjeta con 0 apps e indices -1 (IccCard la da por ABSENT).
  Con indice valido el camino no cambia (SIM bloqueada por operador sigue PERSO -> NETWORK_LOCKED).
- Probado y descartado: ignorar apps con `state=-1`. Entonces queda `apps=0` con `gsmIdx=0` y
  `IccCard.getIccCardState` hace `getApplication(0)`: `FATAL EXCEPTION: main` en com.android.phone.
  El caso `state=-1` (se ve tras LOADED) es mejor dejarlo lanzar la excepcion original
  (`Unrecognized RIL_AppState: -1`): el GET_SIM_STATUS falla sin dano y llega otro estado bueno.
- Verificado: arranque con SIM, READY, 0 FATAL EXCEPTION. Pendiente: reinsertar la SIM en caliente.


### Estado al cierre de la sesion CM7 (2026-10-29)

- Zip final local: `out/target/product/e400/cm-7-20261028-UNOFFICIAL-e400.zip`, md5
  `926e4d64937b5631a9c7a65e208d22f8`, 84117577 bytes (FM 0-15, GPS HAL stock + librpc Y210,
  fix RIL SIM en caliente). Los posts XDA y docs/XDA_POST.md aun citan el zip anterior
  (md5 a0010139..., 84.5 MB) que es el subido a AFH/Drive: al resubir hay que actualizar md5,
  tamano y enlaces, y anadir al changelog: FM volumen 0-15, GPS stock, fix RIL.
- Pendiente: reinsercion de SIM en caliente; GPS fix final (>=5 min al aire libre; "RPC
  authentication error" en SET_SUPL_VERSION sin explicar); llamadas/SMS/datos (SIM Movistar
  activa); confirmar combo de recovery Vol- + Home + Power; backup/restore TWRP y microSD;
  Wi-Fi/BT/standby largos.
- Sin commit en device/lge/e400, vendor/lge/e400 ni arbol TWRP; xda-posts con ediciones locales
  sin push (commit d444793 es lo ultimo publicado).


### USB OTG host y comprobaciones del 2026-11-01

- OTG host funciona sin tocar el kernel: `OTG State: a_host`, pendrive 16 GB vfat montado solo en
  `/mnt/usbdisk`. Cambios: `vold.fstab` (`usbdisk`), `init.e0.rc` (`mkdir /mnt/usbdisk`, debugfs,
  triggers `sys.otg.mode`) y `OtgSwitch` en `PRODUCT_PACKAGES` (rama `gingerbread` del repo de la app,
  bajada por local_manifest). `OTGSC` (0xa08001a4) = 0x09200D20: bit 8 (ID) = 1, el pin no llega.
- Busqueda previa (web y GitHub de CyanogenMod): no hay parche de OTG para CM7/Gingerbread publicado;
  `vold.fstab` con `usbdisk` es el camino estandar de CM en equipos con host nativo (Galaxy S2,
  Xoom, AT100). La novedad aqui es el interruptor por propiedad/app por el pin ID sin cablear.
- Acelerometro (BMA250) confirmado con giros reales: `WindowManager` registra rotaciones 0-1-3.
  La fila de README quedaba en rojo por una nota antigua.
- GPU: kgsl-3d0 recibe trabajo solo de apps OpenGL (Galeria 3D carga Adreno y el contador de
  interrupciones sube); SurfaceFlinger compone con MDP (`debug.composition.type=mdp`) sin GPU.
  Reloj de GPU fijo en 133 MHz. El log muestra `eglCreateImageKHR ...` en cada transicion de
  `system_server` (ruido del blob Adreno; el contador `ret` sube sin efecto visible).
- Boton Home "sin respuesta": falso positivo; el primer arranque tras un wipe tiene carga ~10.9 a los
  3 min. Con el sistema asentado responde bien.
- Instalado con TWRP estable (kernel 2.6.38); el TWRP de kernel 3.4 rechaza el ext4 del zip y se reinicia.


### E/Adreno200-EGL eglCreateImageKHR: ruido del blob, no es un bug (2026-12-17)

- Salida: grupos de 6 lineas `E/Adreno200-EGL: eglCreateImageKHR 3835/3848/3861/3866/3892/3929,ret = N`
  desde el hilo `SurfaceFlinger` de `system_server`. `N` es un contador que solo sube.
- Origen: `TextureManager::initEglImage` (services/surfaceflinger/TextureManager.cpp) llama a
  `eglCreateImageKHR` por cada buffer nuevo de una capa; el texto lo imprime
  `libEGL_adreno200.so` (blob, trae `qeglTraceAPI_eglCreateImageKHR`) en llamadas correctas.
- Evidencia de que no falla: 0 lineas `eglCreateImageKHR() failed` ni
  `glEGLImageTargetTexture2DOES ... failed` de SurfaceFlinger (las que registraria SF si fallara),
  capas y formatos normales en `dumpsys SurfaceFlinger`, sin efecto visible. ~83 grupos en ~9 min
  (por buffer nuevo, no por cuadro).
- El stock V10c hace lo mismo (stock-capture/e400/logcat_main.txt: 18 grupos, `ret` 35-52).
- Decision: no se toca (blob propietario, el stock lo emite igual). Si algun dia aparece una linea
  `failed` de SurfaceFlinger, ahi si hay un problema real de buffer/formato.


### Datos moviles: APN de Peru y formato de respuesta del RIL (2026-12-17)

- Con la SIM Movistar actual el telefono SI registra (home, EDGE, 71606); los datos no conectaban.
- Causa 1: `apns-conf.xml` de CM no tiene MCC 716. `configs/apns-conf.xml` = lista de CM + las 2
  entradas de Movistar PE del stock V10c (Internet `movistar.pe`/PAP y MMS), enlazado con
  `PRODUCT_COPY_FILES` en `cyanogen_e400.mk` ANTES de heredar `gsm.mk` (gana la primera regla de copia).
- Causa 2: el libril del stock contesta SETUP_DATA_CALL y DATA_CALL_LIST_CHANGED con
  `version, num, [status, cid, active, type, ifname, addresses, dnses, gateways]` (sin
  suspendRetryTime; leido de un parcel crudo). `QualcommNoSimReadyRIL` lo leia con `responseStrings`
  y `DataConnection.onSetupConnectionCompleted` fallaba con NumberFormatException (parseInt de
  response[0]), dejando la red movil en CONNECTING. `LGEQualcommUiccRIL` intercepta solo
  SETUP_DATA_CALL en `processSolicited` (devuelve {cid, ifname, ip}) y sobreescribe
  `responseDataCallList`.
- Verificado: `interface=rmnet0 ipAddress=... gateway=... DNS1/DNS2` en el log, estado CONNECTED y
  trafico DNS+HTTP por rmnet0 con el Wi-Fi apagado (el operador responde 307, redireccion del
  operador, no es de la ROM). Probado con framework.jar empujado; falta zip completo.
- Pendiente: llamadas, SMS, MMS; el APN Internet del stock es solo `default` (el del C660 anade `supl`).


### Telefonia verificada con SIM Movistar PE (2026-12-17)

- Llamada saliente: DIAL -> DIALING -> ALERTING -> ACTIVE -> HANGUP, audio por el auricular
  (setMode IN_CALL / SND_DEVICE_HANDSET), sin errores de audio. Durante la llamada el tracker
  detiene y reanuda el poll de datos (EDGE no mantiene voz y datos a la vez).
- SMS recibido: UNSOL_RESPONSE_NEW_SMS + SMS_ACKNOWLEDGE, guardado en mmssms.db. SMS enviado:
  SEND_SMS con messageRef y errorCode -1 (sin error) en 3 s, guardado como enviado.
- Ruido conocido: `RILJ: Unrecognized unsol response: 1053` (unsol del libril del stock que el RIL
  de GB no conoce; se descarta sin efecto) y `ContactsProvider: bind failure` (sin cuentas Google).
- Sin probar: llamada entrante, MMS, altavoz/Bluetooth en llamada.
- LatinIME.apk del telefono estaba corrupto (testzip fallaba en META-INF/CERT.SF, md5 distinto del
  del zip flasheado); sin el el teclado no se registraba. El resto de /system coincidia con el zip.
  Se empujo el APK del zip del 17 dic (15 MB). El zip del 1 nov trae un LatinIME de 9,6 MB.


### Zip del 2026-12-17: R.java vieja en un arbol compartido (2026-12-17)

- Sintoma: tras flashear, la barra de estado no arrancaba. `SystemUI` caia en
  `StatusBarService` con `Resources$NotFoundException: res/drawable-ldpi/stat_wifi_off.png ...
  .xml extension required` (`StatusBarIconView` hace `res.getColor(R.drawable.notification_number_text_color)`).
- Causa: `out/target/common/obj` se comparte entre dispositivos. El `R.stamp` de SystemUI era del
  10-nov (otra build) y el `classes.dex` se compilo con IDs de esa R.java, mientras que
  `resources.arsc` quedo identico al de la build buena del 1-nov. Afectados: SystemUI, Phone, Camera
  y LatinIME (mismo arsc, dex distinto).
- Receta: antes de compilar el E400 sobre un `out/` usado por otro dispositivo, borrar
  `out/target/common/obj/APPS/<app>_intermediates` y `out/target/product/e400/obj/APPS/<app>_intermediates`
  (y el `system/app/<app>.apk`) de los apps afectados, y recompilar.
- Validacion: comparar `classes.dex`/`resources.arsc` de cada apk del zip contra una build buena
  (mismo arsc y dex distinto = sospechoso), `zipfile.testzip` de todos los apk, y tras flashear
  `logcat -d | grep -c "FATAL EXCEPTION"` = 0 y `dumpsys activity services com.android.systemui`.
- Zip bueno: cm-7-20261217-UNOFFICIAL-e400.zip, md5 6fe828ba98d1a51edaed68409d3d7b00,
  84131905 B. Flasheado por la microSD sin wipe de datos; 359 archivos de /system iguales al zip,
  sin FATAL, SystemUI y teclado OK (verificado por el usuario), registro y datos moviles OK.
- Flasheo: `/emmc` estaba al 94 % y `adb push` falla en silencio; usar `/mnt/extra-sd` (en TWRP
  `/external_sd`). No encadenar comandos `twrp` justo tras `install`.


- SIM en caliente: no aplica al E400 (la SIM esta bajo la bateria; hay que apagar para cambiarla).
  El fix de `responseIccCardStatus` (indice -1) queda como robustez, sin prueba de reinsercion.

- Llamada entrante verificada (2026-12-17): UNSOL_CALL_RING -> INCOMING (mt, cli=1) -> setMode RINGTONE
  -> ANSWER -> ACTIVE (IN_CALL) -> HANGUP (NORMAL); una entrante sin contestar queda INCOMING_MISSED.
  Sin FATAL. Pendiente de telefonia: MMS y audio por altavoz/Bluetooth en llamada.

- MMS: no se prueba (2026-12-17). No hay evidencia de que Movistar Peru siga ofreciendo MMS ni de que
  `mmsc.telefonicamovistar.com.pe:8088` (entrada del stock) siga vigente; es baja prioridad. La entrada
  APN de MMS queda incluida tal cual. Sin probar tampoco: audio por altavoz/Bluetooth en llamada.

- Altavoz en llamada verificado (2026-12-17, el usuario lo oyo fuerte): setForceUse -> routing=16384
  (DEVICE_OUT_SPEAKER_IN_CALL, 0x4000) -> AudioHardware.cpp:1723 SND_DEVICE_SPEAKER_IN_CALL, doAudioRouteOrMute
  device 7 mMode 2; al colgar vuelve a Handset/NORMAL. La linea "set device to SND_DEVICE_HANDSET" que sale
  justo despues es msm72xx_enable_postproc desactivando el dispositivo anterior (solo conoce SPEAKER/HANDSET/
  HEADSET), no un error de ruteo. Pendiente de telefonia: solo Bluetooth en llamada (y MMS, que no se prueba).


### Suspension profunda verificada (2026-12-17)

- Con USB conectado el kernel no suspende (wakelock usb_bus_active; 0 'Entering mem sleep'). Prueba sin
  USB: `adb tcpip 5555` + `adb connect <ip>:5555`, cable fuera, pantalla apagada 3 min 20 s
  (15:05:14 -> 15:08:34), despertar con el boton. Ojo: con `service.adb.tcp.port` GB deja de atender por
  USB; volver con `adb -s <ip>:5555 usb`. Si un escaneo de la red encuentra otro IP con el puerto 5555 abierto que pide
  autorizacion, no es el E400 (el adbd de GB no autentica): no tocarlo.
- Resultado: 70 ciclos `suspend: exit suspend, ret = 0`, ningun fallo/aborto/oops, late_resume completo
  (mdp, msmfb, wlan, kgsl, bma250, mcs8000 tactil, bu61800 backlight), pantalla encendida
  ([1,3] power_screen_state) y respuesta normal. 69 de los despertares fueron por el wakelock `mmc2`
  (SDIO del Wi-Fi, ~1 cada 3 s: trafico de la conexion adb por Wi-Fi), el ultimo por rpcrotuer_smd_xprt.
- El "no despierta siempre" del README no se reprodujo en esta prueba. Sin probar: standby largo
  (horas), con Wi-Fi apagado y con la SIM en espera; consumo en reposo.


### Sensores: proximidad, brujula y acelerometro (2026-12-17)

- Acelerometro BMA250: plano (2,-21,-251) -> de pie (-24,235,-6) (la gravedad pasa de z a y); WindowManager rota.
- Proximidad GP2AP (`proximity_gp2ap`, i2c 4-0044, input event6, ABS_DISTANCE 0=cerca/1=lejos): el sensor
  real es `/sys/devices/platform/i2c-gpio.4/i2c-4/4-0044/enable` (la ruta que tiene `sensord` cableada;
  con `echo 1` genera eventos 0/1 e interrupciones `proximity_irq`). El P500 (Optimus One) usa el mismo
  sensor en el mismo bus. Los `chmod` de `3-0044`/`5-0044` de init.e0.rc son los del stock y no cubren el
  bus 4: no es la causa de nada (el stock es igual y `sensord` va como root).
- VERIFICADO en llamada: al contestar, el sistema enciende el sensor (`prox_power_set() Power On`) y apaga
  la pantalla con razon 4 (`power_screen_state [0,4,..]`) y la enciende al alejarlo; Power Off al colgar.
- Falsa alarma: dos pruebas previas "fallaron" porque yo tenia `svc power stayon true` activado y/o el
  telefono estaba horizontal (la app Phone no pide el wake lock de proximidad en horizontal ni con altavoz
  o audifonos: PhoneApp.updateProximitySensorMode). No faltaba nada en el device tree.
- Brujula BMM050 (`bmm_early_suspend` duerme el chip al apagar la pantalla): con la pantalla encendida
  `op_mode=0` y `value_raw` cambia con la orientacion (-182,235,-347 plano / -227,186,-427 de pie); con la
  pantalla apagada el valor se queda congelado. Sin probar en una app de brujula ni calibracion.
- Trampa: no dejar `svc power stayon true` al probar el apagado de pantalla por proximidad.
