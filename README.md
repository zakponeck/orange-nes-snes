# 🍊 Orange NES+SNES

Una sola APK Android con **NES y SNES**, de **zakponeck** (vargvikernes05@gmail.com).
Créditos también en la app: botón **⚙ Ajustes** en la pantalla principal.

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
- **Sync:** respaldo ZIP de saves/estados/carátulas (exportar/importar) y
  subida/bajada por **WebDAV** con tu servidor.
- APK universal: arm64-v8a, armeabi-v7a, x86_64 y x86. Android 7+.
- **GitHub Actions:** workflow listo en `docs/build.yml` y secrets de firma ya
  configurados; falta moverlo a `.github/workflows/build.yml` con un acceso con
  permiso `workflow` (el token actual no lo tiene y GitHub rechaza el push).
  Al activarlo, compila en cada push a `main` y publica el APK firmado en
  **GitHub Releases** al etiquetar `v*`. Mientras tanto el APK se compila con
  `./build.sh` y se publica en Releases con la misma firma.

**No incluye juegos, ROMs ni BIOS.** Usa solo copias de tus propios cartuchos.
Formatos: `.nes .fds .unf .unif` y `.sfc .smc .fig .swc .bs` (también dentro de ZIP).

Licencias y créditos: `docs/LICENCIAS.md`.
