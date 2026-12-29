# 🍊 Orange NES+SNES

Una sola APK Android con **NES y SNES**, de **zakponeck** (vargvikernes05@gmail.com).
Créditos también en la app: barra lateral **☰** → **⚙ Ajustes y créditos**.

## v1.6.2 (pulido)
- **⚙ Ajustes** ahora trae **✨ Novedades, 🧪 Qué probar en tu teléfono y
  ⚠️ Límites honestos** (480p/720p/1080p suave = presentación bilineal, no
  render nativo; RetroAchievements = perfil/puntos sin desbloqueo en
  servidor; WiFi = mismo juego y misma red/VPN), y el botón
  **🔄 Buscar actualización** también vive en Ajustes (antes solo en ☰).
- Sin cambios de núcleos, controles, saves ni estados. Misma firma que
  v1.6.1: instala encima conservando biblioteca y datos. Sin juegos ni BIOS.
  Compilado no es probado: falta prueba en el realme C75.

- **NES:** núcleo libre **FCEUmm** (libretro), GPL-2.0 — https://github.com/libretro/libretro-fceumm
- **SNES:** núcleo libre **bsnes-mercury** (libretro), GPL-3.0 — https://github.com/libretro/bsnes-mercury
- Puente libretro propio, biblioteca con búsqueda/filtros/favoritos, carátulas
  (propias o generadas), importar ROMs sueltas o en ZIP, escanear carpeta/SD.
- Controles táctiles redondos translúcidos con d-pad en cruz, **movibles y
  redimensionables** (arrastrar + pellizcar),
  tamaño/opacidad, perfiles por orientación y sistema, mando físico y teclado.
- **10 estados** por juego con miniatura, **rewind** de ~30 s, **cheats**
  (Game Genie NES / Game Genie y Pro Action Replay SNES), velocidad
  0.5x/1x/2x/4x, captura PNG, selector de resolución de presentación
  (Original píxel perfecto / 480p / 720p / 1080p suave bilineal), sonido con silencio.
- **Sync:** respaldo ZIP de saves/estados/carátulas/notas (exportar/importar),
  subida/bajada por **WebDAV** y versiones locales (últimas 5).
- **v1.3:** multijugador **WiFi** mismo juego (anfitrión P1 / invitado P2 por IP,
  sincronización de estado), carátula online **solo si la pides** (libretro
  thumbnails), parches **IPS/UPS/BPS** creando ROM nueva, logros locales +
  perfil RetroAchievements, estadísticas, skins, shaders CRT/LCD/scanlines/
  saturado/viñeta, grabación **MP4** 10 s, notas/guías offline, acceso directo
  por juego y volumen por juego.
- **v1.3.1 (pulido):** controles con mínimo táctil de 48dp (SELECT/START/L/R/☰/↶
  más grandes), controles siempre dentro de la zona segura (barras/corte de
  pantalla, sin recorte al mover/redimensionar), biblioteca con medidas en dp,
  botones ≥48dp, estado vacío claro y dibujo sin asignaciones por fotograma.
- **v1.3.2 (pulido):** biblioteca fluida (filas recicladas, carátulas en
  caché y al tamaño visible, buscar/filtrar sin reescanear disco, filtro
  activo resaltado, botones redondos con texto completo), batería (al salir
  a segundo plano se pausa emulación y audio; pantalla encendida jugando),
  dibujo sin asignaciones por fotograma (controles, shaders, viñeta),
  SELECT/START con texto que cabe siempre y controles recolocados al rotar.
- **v1.4.0 (diseño compacto premium):** biblioteca arriba desde que abre,
  barra lateral deslizable **☰** (botón o gesto desde el borde izquierdo;
  Biblioteca, Importar, Escanear, Sync, Estadísticas, Logros y Ajustes),
  botones compactos, sin cuadros naranjas (grafito/lavanda, acento lavanda
  en controles; la skin «Naranja» sigue como opción), filas compactas con
  botón ▶ a la derecha. Al importar ROMs/ZIP, escanear carpeta o crear una
  ROM parcheada se limpia filtro/búsqueda, la ROM queda resaltada como
  «recién importada» y la lista se desplaza hasta ella para que se vea.
- **v1.4.1 (ajuste de menú):** todo el menú vive en la barra lateral
  deslizable ☰ (buscar, filtros Todos/NES/SNES/★, importar, escanear, Sync,
  Estadísticas, Logros y Ajustes); arriba solo queda la barra compacta y la
  biblioteca con sus portadas. La barra empuja la biblioteca al abrirse, así
  no tapa las portadas, y se cierra al elegir una opción/filtro, al buscar,
  deslizando, tocando fuera o con Atrás.
- **v1.5.0 (periféricos y packs):** **multitap SNES / Four Score NES** hasta
  4 jugadores con mandos Bluetooth/USB (asignación P1–P4 por orden de conexión,
  stick/hat incluidos; parche propio al puente bsnes que cortaba los ids del
  multitap), **Zapper NES** y **Super Scope SNES** táctiles (toca la imagen
  para apuntar/disparar, mira en pantalla, segundo dedo = cursor en Scope),
  **MSU-1 SNES** (importa `.msu`/`.pcm` junto a la ROM, también en ZIP o
  escaneo; insignia 💿 en biblioteca), **HD packs NES** (FCEUmm compilado con
  `HAVE_HDPACK=1`; importa el ZIP con `hires.txt` desde el menú del juego,
  insignia 🖼), **RetroAchievements** en el juego (perfil/puntos y preferencia
  hardcore; sin desbloqueo en servidor porque los núcleos no integran
  rcheevos), 5 skins nuevas (Cristal naranja, Carbono, Océano, Sakura, AMOLED)
  y barra lateral con **Periféricos y packs** y **RetroAchievements**.
  Periférico por juego en ☰ → Periférico.
- APK universal: arm64-v8a, armeabi-v7a, x86_64 y x86. Android 7+.
- **GitHub Actions:** workflow activo en `.github/workflows/build.yml`;
  compila el APK firmado en cada push a `main` y lo sube como artefacto.
  Los APK de **GitHub Releases** se publican con la misma firma.

**No incluye juegos, ROMs ni BIOS.** Usa solo copias de tus propios cartuchos.
Formatos: `.nes .fds .unf .unif` y `.sfc .smc .fig .swc .bs` (también dentro de ZIP).

Licencias y créditos: `docs/LICENCIAS.md`.
- **v1.5.1 (pulido):** biblioteca más fluida (caché de carátulas conservada al
  volver, metadatos sin tocar disco por fila, fondo de fila reutilizado),
  barra lateral desplazable y con ancho seguro en pantallas pequeñas/horizontal
  (sigue empujando la biblioteca, sin tapar portadas), insets con corte de
  pantalla en la barra, shaders CRT/LCD/scanlines/viñeta pre-renderizados
  (sin cientos de rectángulos por fotograma), D-pad sin redibujos innecesarios,
  rewind cada 3 s, multijugador y pantalla encendida solo en primer plano
  (batería), hilos detenidos antes de descargar el núcleo y diálogos propios
  Orange redondeados. Créditos zakponeck + vargvikernes05@gmail.com.
- **v1.5.2 (pulido):** arranque y biblioteca sin bloquear la pantalla (escaneo de ROMs/estados/MSU-1/HD packs en hilo de fondo, sin doble escaneo al abrir), carátulas decodificadas en segundo plano con placeholder cacheado (scroll sin decodificar ni tocar disco/prefs por fila), búsqueda con espera de 120 ms, favorito instantáneo sin reescanear, táctiles de 48dp en ☰/buscar/filtros/botones/▶/barra lateral y filas/botones de diálogo, diálogos Orange con campos propios redondeados (WebDAV, RetroAchievements, notas), insets con corte de pantalla en biblioteca y juego, barra lateral que recalcula su ancho al rotar y sigue empujando la biblioteca sin tapar portadas. Créditos zakponeck + vargvikernes05@gmail.com.
- **v1.5.3:** **↺ Reiniciar juego visible arriba** en el menú en juego, justo tras Guardar/Cargar estado, con confirmación: conserva tu partida (.sav) y tus estados guardados; el progreso no guardado se pierde. Reinicia sin cerrar la app y limpia rewind y botones presionados. Créditos zakponeck + vargvikernes05@gmail.com.
- **v1.5.4:** arreglo de pantalla negra: el puente entrega al núcleo los bytes completos de la ROM junto a su ruta (bsnes-mercury espera datos, no solo ruta), Play abre el juego exacto tocado sin fast-scroll ni gesto de barra lateral (solo ☰ o borde izquierdo), SELECT/START sin solape en vertical. Controles redondos conservados. Créditos zakponeck + vargvikernes05@gmail.com.
- **v1.5.5:** escaneo de carpeta en segundo plano con progreso y botón
  cancelar, sin pantalla negra. Créditos zakponeck + vargvikernes05@gmail.com.
- **v1.5.7 (pulido):** mando desconectado ya no deja botones pegados, multijugador valida paquetes de estado (uno dañado cerraba la app), ajustes guardados fuera de rango ya no cierran el menú, cierre seguro de hilos/núcleo y Buscar actualización sin diálogo tardío al salir. Créditos zakponeck + vargvikernes05@gmail.com. Sin juegos ni BIOS.
- **v1.5.6 (pulido):** botones ya no quedan pegados (al abrir el menú ☰,
  pausar, rotar o perder foco se sueltan todos; ☰/↶ no quedan marcados),
  el juego se pausa de verdad con menú/diálogos/editar controles (antes
  seguía corriendo detrás; en multijugador no, para no desincronizar) y
  editar controles por fin permite arrastrar/pellizcar (barra flotante con
  Listo/Restablecer; el diálogo modal lo bloqueaba), ritmo real del núcleo
  PAL ~50 fps / NTSC ~60.1 fps (antes fijo a 60: PAL iba rápido), audio sin
  ráfaga vieja al volver de segundo plano, sin canales intercambiados y
  ajustado a velocidad 0.5x/2x/4x sin retraso acumulado, estados/rewind/
  captura/importaciones honestos (si el núcleo o el archivo falla, lo dice;
  ya no «Cargado» falso), importación/respaldo atómicos (temporal + rename:
  un corte no trunca ROM/.sav/estado/carátula; restaurar valida todo el ZIP
  antes de tocar datos; HD pack se cambia de golpe conservando el anterior;
  escanear no pisa otra ROM distinta con el mismo nombre, se guarda como
  «(2)»), escaneo con omitidos/errores contados y cancelado al cerrar,
  SELECT/START separados aunque se muevan, exportar .sav ya no se cruza con
  exportar respaldo al cancelar, contraseña WebDAV/RetroAchievements no se
  borra al guardar sin reescribirla, acceso directo abre el juego aunque la
  biblioteca ya esté abierta. Agregados que faltaban: **🎞 GIF animado
  (5 s)** propio (GIF89a/LZW, ☰ → Grabar GIF), **🎛 controles por juego**
  opcional (☰ → Controles; cada juego su diseño, o compartidos por
  sistema) y **🔄 Buscar actualización** manual en ☰ de la biblioteca
  (consulta el último Release, solo si la pides, y descarga el APK de la
  misma firma). Ya tenía: portadas, trucos, shaders CRT/LCD/scanlines,
  rewind, captura PNG/MP4, respaldo WebDAV/ZIP, estadísticas/logros,
  skins/temas y multijugador WiFi. Misma firma: instala encima conservando
  biblioteca, saves, estados y controles. Sin juegos ni BIOS.
  Créditos zakponeck + vargvikernes05@gmail.com.
- **v1.5.8 (ZIP sin duplicar + controles):** importar/escanear ZIP y ROMs ya no copia ni descomprime juegos en datos: la biblioteca guarda referencias ligeras al archivo original (ZIP indexado por directorio central) y al jugar se lee solo ese juego a memoria. ☰ → **🧹 Liberar espacio** convierte copias internas antiguas verificadas por tamaño+CRC y borra temporales de caché sin tocar originales, partidas ni estados; si mueves/borras el original, el juego pide reimportarlo. MSU-1 (.msu/.pcm) y HD packs se siguen importando como packs. Nuevos **estilos de controles** por juego en ☰ del juego: redondos clásicos, cuadrados suaves, pastilla, cristal, sólido retro y **palanca analógica** con diagonales, además de las skins de color. Créditos zakponeck + vargvikernes05@gmail.com. Sin juegos ni BIOS.
- **v1.5.9 (ocultar botones uno por uno):** en el juego, ☰ → **🎮 Editar
  controles** → **👁 Ocultar / mostrar botones**: cada botón se oculta o se
  muestra por separado (NES: D-PAD/palanca, B, A, SELECT, START y ↶;
  SNES además Y, X, L y R), también desde la barra de **Mover botones**
  (👁 Botones, mantener pulsado un botón para ocultarlo y tocar su fantasma
  ✕ para mostrarlo) y **Mostrar todos**. Se guarda en el mismo ámbito que
  posiciones/tamaños (compartido por sistema+orientación, o solo ese juego
  si «Controles: solo este juego» está activo); D-PAD y palanca comparten
  el oculto al cambiar de estilo. Un botón oculto no se ve ni recibe toques
  jugando y al mostrarlo vuelve a su misma posición/tamaño. El ☰ siempre
  queda visible para abrir el menú. Misma firma: instala encima conservando
  biblioteca, saves, estados y controles. Créditos zakponeck +
  vargvikernes05@gmail.com. Sin juegos ni BIOS.
- **v1.6.0 (selector de resolución de presentación):** en **⚙ Ajustes**
  (botón 🖥 Resolución) y en el juego, ☰ → **🖥 Resolución**: **Original ·
  píxel perfecto** (sin suavizar, escala entera), **480p suave**, **720p
  suave** (por defecto, recomendado) y **1080p suave**, con suavizado
  bilineal. Se guarda, se aplica al momento y sustituye al antiguo filtro
  suave/píxel que no se guardaba. Honesto: NES y SNES se siguen dibujando
  en su resolución nativa; 480p/720p/1080p solo suavizan la presentación,
  **no es render interno HD** ni crea detalle nuevo, y 1080p gasta más
  batería (480p ahorra). Si un HD pack NES o un modo hi-res SNES ya
  entrega un cuadro mayor que el destino, se muestra directo sin bajarlo.
  Misma firma: instala encima conservando biblioteca, saves, estados y
  controles. Créditos zakponeck + vargvikernes05@gmail.com. Sin juegos ni BIOS.
- **v1.6.1 (pulido):** importar ROMs/ZIP, parches, HD packs y respaldos ya
  corre en hilo fondo (un ZIP grande ya no congela la biblioteca); un solo
  diálogo a la vez en biblioteca, juego y Extras (doble toque ya no apila
  menús ni abre dos veces el emulador ni dos selectores); «▦ Biblioteca»
  vuelve a Todos y limpia la búsqueda (era botón muerto); controles por
  defecto propios en horizontal sin solapes (lo que ya moviste se conserva);
  barra de Editar controles dentro de la zona segura; si un juego no carga
  ya no suma tiempo jugado absurdo ni cierra al salir. Reiniciar juego sigue
  en ☰ con confirmación y el ☰ nunca se oculta. Misma firma: instala encima.
  Créditos zakponeck + vargvikernes05@gmail.com. Sin juegos ni BIOS.
