# 🍊 Orange NES+SNES

Una sola APK Android con **NES y SNES**, de **zakponeck** (vargvikernes05@gmail.com).
Créditos también en la app: barra lateral **☰** → **⚙ Ajustes y créditos**.

- **NES:** núcleo libre **FCEUmm** (libretro), GPL-2.0 — https://github.com/libretro/libretro-fceumm
- **SNES:** núcleo libre **bsnes-mercury** (libretro), GPL-3.0 — https://github.com/libretro/bsnes-mercury
- Puente libretro propio, biblioteca con búsqueda/filtros/favoritos, carátulas
  (propias o generadas), importar ROMs sueltas o en ZIP, escanear carpeta/SD.
- Controles táctiles redondos translúcidos con d-pad en cruz, **movibles y
  redimensionables** (arrastrar + pellizcar),
  tamaño/opacidad, perfiles por orientación y sistema, mando físico y teclado.
- **10 estados** por juego con miniatura, **rewind** de ~30 s, **cheats**
  (Game Genie NES / Game Genie y Pro Action Replay SNES), velocidad
  0.5x/1x/2x/4x, captura PNG, filtro píxel/suave, sonido con silencio.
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
