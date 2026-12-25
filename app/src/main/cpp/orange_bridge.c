// Orange NES+SNES — puente libretro propio hacia FCEUmm (NES) y bsnes-mercury (SNES).
#include <jni.h>
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <stdbool.h>
#include <pthread.h>

struct retro_game_info { const char* path; const void* data; size_t size; const char* meta; };
struct retro_system_info { const char* library_name; const char* library_version; const char* valid_extensions; bool need_fullpath; bool block_extract; };
struct retro_game_geometry { unsigned base_width, base_height, max_width, max_height; float aspect_ratio; };
struct retro_system_timing { double fps; double sample_rate; };
struct retro_system_av_info { struct retro_game_geometry geometry; struct retro_system_timing timing; };
struct retro_variable { const char* key; const char* value; };

#define ENV_GET_CAN_DUPE 3
#define ENV_GET_SYSTEM_DIRECTORY 9
#define ENV_SET_PIXEL_FORMAT 10
#define ENV_GET_VARIABLE 15
#define ENV_GET_VARIABLE_UPDATE 17
#define ENV_GET_CORE_ASSETS_DIRECTORY 30
#define ENV_GET_SAVE_DIRECTORY 31
#define ENV_GET_LANGUAGE 39
#define ENV_GET_CORE_OPTIONS_VERSION 53

typedef bool (*env_t)(unsigned, void*);
typedef void (*video_t)(const void*, unsigned, unsigned, size_t);
typedef void (*audio_t)(int16_t, int16_t);
typedef size_t (*audio_batch_t)(const int16_t*, size_t);
typedef void (*poll_t)(void);
typedef int16_t (*state_t)(unsigned, unsigned, unsigned, unsigned);

static void* handle = NULL;
static struct {
    void (*set_environment)(env_t); void (*set_video_refresh)(video_t);
    void (*set_audio_sample)(audio_t); void (*set_audio_sample_batch)(audio_batch_t);
    void (*set_input_poll)(poll_t); void (*set_input_state)(state_t);
    void (*init)(void); void (*deinit)(void);
    void (*get_system_av_info)(struct retro_system_av_info*);
    void (*set_controller_port_device)(unsigned, unsigned);
    void (*reset)(void); void (*run)(void);
    size_t (*serialize_size)(void); bool (*serialize)(void*, size_t);
    bool (*unserialize)(const void*, size_t);
    bool (*load_game)(const struct retro_game_info*); void (*unload_game)(void);
    void* (*get_memory_data)(unsigned); size_t (*get_memory_size)(unsigned);
    void (*cheat_reset)(void); void (*cheat_set)(unsigned, bool, const char*);
} R;

#define MAX_W 2048
#define MAX_H 2048
static uint16_t framebuf[MAX_W * MAX_H];
static unsigned frame_w = 256, frame_h = 240, pixel_format = 2;
static volatile int buttons[4][16];
static volatile int pointer_x = 0, pointer_y = 0, pointer_pressed = 0;
static volatile int gun_x = 128, gun_y = 120, gun_sent_x = 128, gun_sent_y = 120;
static volatile int gun_trigger = 0, gun_cursor = 0, gun_turbo = 0, gun_pause = 0;
static char system_dir[1024] = "", save_dir[1024] = "";
static double sample_rate = 48000;
static double core_fps = 60.0;

#define AUDIO_CAP (65536 * 2)
static int16_t audio_buf[AUDIO_CAP];
static volatile size_t audio_head = 0, audio_tail = 0;
static pthread_mutex_t audio_lock = PTHREAD_MUTEX_INITIALIZER;

static bool env_cb(unsigned cmd, void* data) {
    switch (cmd) {
        case ENV_SET_PIXEL_FORMAT: pixel_format = *(unsigned*)data; return pixel_format <= 2;
        case ENV_GET_SYSTEM_DIRECTORY: case ENV_GET_CORE_ASSETS_DIRECTORY:
            *(const char**)data = system_dir; return true;
        case ENV_GET_SAVE_DIRECTORY: *(const char**)data = save_dir; return true;
        case ENV_GET_VARIABLE: {
            struct retro_variable* var = (struct retro_variable*)data;
            var->value = NULL;
            if (!strcmp(var->key, "fceumm_zapper_mode")) var->value = "touchscreen";
            else if (!strcmp(var->key, "fceumm_hdpacks")) var->value = "enabled";
            else if (!strcmp(var->key, "fceumm_show_crosshair")) var->value = "enabled";
            return var->value != NULL;
        }
        case ENV_GET_VARIABLE_UPDATE: *(bool*)data = false; return true;
        case ENV_GET_CAN_DUPE: *(bool*)data = true; return true;
        case ENV_GET_CORE_OPTIONS_VERSION: *(unsigned*)data = 0; return true;
        case ENV_GET_LANGUAGE: *(unsigned*)data = 0; return true;
        default: return false;
    }
}
static uint16_t to565(uint32_t px) {
    if (pixel_format == 2) return (uint16_t)px;
    if (pixel_format == 1) { // XRGB8888
        unsigned r = (px >> 16) & 255, g = (px >> 8) & 255, b = px & 255;
        return (uint16_t)(((r >> 3) << 11) | ((g >> 2) << 5) | (b >> 3));
    }
    // 0RGB1555
    unsigned r = (px >> 10) & 31, g = (px >> 5) & 31, b = px & 31;
    return (uint16_t)((r << 11) | ((g << 1) << 5) | b);
}
static void video_cb(const void* data, unsigned w, unsigned h, size_t pitch) {
    if (!data || !w || !h) return;
    if (w > MAX_W) w = MAX_W;
    if (h > MAX_H) h = MAX_H;
    frame_w = w; frame_h = h;
    for (unsigned y = 0; y < h; y++) {
        const uint8_t* row = (const uint8_t*)data + y * pitch;
        for (unsigned x = 0; x < w; x++) {
            uint32_t px = (pixel_format == 1) ? ((const uint32_t*)row)[x] : ((const uint16_t*)row)[x];
            framebuf[y * w + x] = to565(px);
        }
    }
}
static void audio_push(int16_t l, int16_t r) {
    pthread_mutex_lock(&audio_lock);
    size_t next = (audio_head + 2) % AUDIO_CAP;
    if (next != audio_tail) {
        audio_buf[audio_head] = l; audio_buf[audio_head + 1] = r;
        audio_head = next;
    }
    pthread_mutex_unlock(&audio_lock);
}
static void audio_cb(int16_t l, int16_t r) { audio_push(l, r); }
static size_t audio_batch_cb(const int16_t* data, size_t frames) {
    // Un solo bloqueo por lote (antes: uno por muestra = contencion y tirones)
    pthread_mutex_lock(&audio_lock);
    for (size_t i = 0; i < frames; i++) {
        size_t next = (audio_head + 2) % AUDIO_CAP;
        if (next == audio_tail) break; // lleno: descartar, nunca bloquear al nucleo
        audio_buf[audio_head] = data[i * 2];
        audio_buf[audio_head + 1] = data[i * 2 + 1];
        audio_head = next;
    }
    pthread_mutex_unlock(&audio_lock);
    return frames;
}
static void clear_audio_locked(void) { audio_head = audio_tail = 0; }
static void poll_cb(void) {}
static int16_t state_cb(unsigned port, unsigned device, unsigned index, unsigned id) {
    (void)index;
    unsigned base = device & 0xff;
    if (base == 1) { // JOYPAD / GAMEPAD / MULTITAP
        if (id >= 12 && id < 48) { // bsnes multitap: jugador*12 + boton
            unsigned player = id / 12, btn = id % 12;
            return buttons[player][btn] ? 1 : 0;
        }
        if (port < 4 && id < 16) return buttons[port][id] ? 1 : 0;
        return 0;
    }
    if (base == 6) { // POINTER (Zapper tactil FCEUmm)
        if (id == 0) return (int16_t)pointer_x;
        if (id == 1) return (int16_t)pointer_y;
        if (id == 2) return pointer_pressed ? 1 : 0;
        return 0;
    }
    if (base == 2) { // MOUSE (Zapper como raton)
        if (id == 2) return pointer_pressed ? 1 : 0;
        return 0;
    }
    if (base == 4) { // LIGHTGUN (Super Scope bsnes: X/Y relativos)
        if (id == 0) { int d = gun_x - gun_sent_x; gun_sent_x = gun_x; return (int16_t)d; }
        if (id == 1) { int d = gun_y - gun_sent_y; gun_sent_y = gun_y; return (int16_t)d; }
        if (id == 2) return gun_trigger ? 1 : 0;
        if (id == 3) return gun_cursor ? 1 : 0;
        if (id == 4) return gun_turbo ? 1 : 0;
        if (id == 5 || id == 6) return gun_pause ? 1 : 0;
        return 0;
    }
    return 0;
}
#define SYM(name) do { R.name = dlsym(handle, "retro_" #name); if (!R.name) return JNI_FALSE; } while (0)

JNIEXPORT jboolean JNICALL Java_com_zakponeck_orangenessnes_Native_loadCore(JNIEnv* env, jclass cls, jstring core, jstring sys, jstring save) {
    (void)cls;
    if (handle) { if (R.deinit) R.deinit(); dlclose(handle); handle = NULL; }
    const char* c = (*env)->GetStringUTFChars(env, core, NULL);
    const char* s = (*env)->GetStringUTFChars(env, sys, NULL);
    const char* v = (*env)->GetStringUTFChars(env, save, NULL);
    snprintf(system_dir, sizeof(system_dir), "%s", s ? s : "");
    snprintf(save_dir, sizeof(save_dir), "%s", v ? v : "");
    handle = dlopen(c, RTLD_NOW | RTLD_LOCAL);
    (*env)->ReleaseStringUTFChars(env, core, c);
    (*env)->ReleaseStringUTFChars(env, sys, s);
    (*env)->ReleaseStringUTFChars(env, save, v);
    if (!handle) return JNI_FALSE;
    memset(&R, 0, sizeof(R));
    SYM(set_environment); SYM(set_video_refresh); SYM(set_audio_sample);
    SYM(set_audio_sample_batch); SYM(set_input_poll); SYM(set_input_state);
    SYM(init); SYM(deinit); SYM(get_system_av_info); SYM(set_controller_port_device);
    SYM(reset); SYM(run); SYM(serialize_size); SYM(serialize); SYM(unserialize);
    SYM(load_game); SYM(unload_game); SYM(get_memory_data); SYM(get_memory_size);
    SYM(cheat_reset); SYM(cheat_set);
    R.set_environment(env_cb); R.set_video_refresh(video_cb);
    R.set_audio_sample(audio_cb); R.set_audio_sample_batch(audio_batch_cb);
    R.set_input_poll(poll_cb); R.set_input_state(state_cb);
    R.init();
    return JNI_TRUE;
}
static jboolean load_game_common(const char* p, const uint8_t* rom_data, size_t rom_size) {
    if (!handle || !p || !rom_data || !rom_size) return JNI_FALSE;
    memset(framebuf, 0, sizeof(framebuf));
    memset(buttons, 0, sizeof(buttons));
    pointer_pressed = gun_trigger = gun_cursor = 0;
    pthread_mutex_lock(&audio_lock); clear_audio_locked(); pthread_mutex_unlock(&audio_lock);
    sample_rate = 48000; core_fps = 60.0;
    struct retro_game_info info = { p, rom_data, rom_size, NULL };
    bool ok = R.load_game(&info);
    if (ok) {
        R.set_controller_port_device(0, 1); R.set_controller_port_device(1, 1);
        struct retro_system_av_info av; memset(&av, 0, sizeof(av));
        R.get_system_av_info(&av);
        if (av.timing.sample_rate > 8000) sample_rate = av.timing.sample_rate;
        if (av.timing.fps > 30 && av.timing.fps < 80) core_fps = av.timing.fps;
        if (av.geometry.base_width) { frame_w = av.geometry.base_width; frame_h = av.geometry.base_height; }
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}
JNIEXPORT jboolean JNICALL Java_com_zakponeck_orangenessnes_Native_loadGameBytes(JNIEnv* env, jclass cls, jstring path, jbyteArray data) {
    (void)cls; if (!handle || !path || !data) return JNI_FALSE;
    const char* p = (*env)->GetStringUTFChars(env, path, NULL);
    jsize len = (*env)->GetArrayLength(env, data);
    jbyte* bytes = len > 0 ? (*env)->GetByteArrayElements(env, data, NULL) : NULL;
    jboolean ok = (p && bytes) ? load_game_common(p, (const uint8_t*)bytes, (size_t)len) : JNI_FALSE;
    if (bytes) (*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
    if (p) (*env)->ReleaseStringUTFChars(env, path, p);
    return ok;
}
JNIEXPORT jboolean JNICALL Java_com_zakponeck_orangenessnes_Native_loadGame(JNIEnv* env, jclass cls, jstring path) {
    (void)cls; if (!handle) return JNI_FALSE;
    const char* p = (*env)->GetStringUTFChars(env, path, NULL);
    // bsnes-mercury declara need_fullpath=false: espera los bytes de la ROM en
    // info.data/info.size. Pasar solo la ruta cargaba un cartucho vacio y la
    // pantalla quedaba negra sin sonido. FCEUmm acepta ruta + datos, asi que
    // se entrega siempre el archivo completo junto a su ruta.
    uint8_t* rom_data = NULL; size_t rom_size = 0;
    FILE* rom_file = p ? fopen(p, "rb") : NULL;
    if (rom_file) {
        if (fseek(rom_file, 0, SEEK_END) == 0) {
            long len = ftell(rom_file);
            if (len > 0 && fseek(rom_file, 0, SEEK_SET) == 0) {
                rom_data = (uint8_t*)malloc((size_t)len);
                if (rom_data && fread(rom_data, 1, (size_t)len, rom_file) == (size_t)len)
                    rom_size = (size_t)len;
                else { free(rom_data); rom_data = NULL; }
            }
        }
        fclose(rom_file);
    }
    if (!rom_data || !rom_size) {
        (*env)->ReleaseStringUTFChars(env, path, p);
        return JNI_FALSE;
    }
    jboolean ok = load_game_common(p, rom_data, rom_size);
    free(rom_data);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return ok;
}
JNIEXPORT void JNICALL Java_com_zakponeck_orangenessnes_Native_runFrame(JNIEnv* env, jclass cls) { (void)env; (void)cls; if (handle) R.run(); }
JNIEXPORT jint JNICALL Java_com_zakponeck_orangenessnes_Native_copyFrame(JNIEnv* env, jclass cls, jobject buf) {
    (void)cls;
    void* dst = (*env)->GetDirectBufferAddress(env, buf);
    if (dst) memcpy(dst, framebuf, (size_t)frame_w * frame_h * 2);
    return (jint)(frame_w | (frame_h << 16));
}
JNIEXPORT jint JNICALL Java_com_zakponeck_orangenessnes_Native_sampleRate(JNIEnv* env, jclass cls) { (void)env; (void)cls; return (jint)(sample_rate + 0.5); }
JNIEXPORT jdouble JNICALL Java_com_zakponeck_orangenessnes_Native_fps(JNIEnv* env, jclass cls) { (void)env; (void)cls; return core_fps; }
JNIEXPORT void JNICALL Java_com_zakponeck_orangenessnes_Native_clearAudio(JNIEnv* env, jclass cls) {
    (void)env; (void)cls;
    pthread_mutex_lock(&audio_lock); clear_audio_locked(); pthread_mutex_unlock(&audio_lock);
}
JNIEXPORT jint JNICALL Java_com_zakponeck_orangenessnes_Native_drainAudio(JNIEnv* env, jclass cls, jshortArray out) {
    (void)cls;
    jsize cap = (*env)->GetArrayLength(env, out);
    int16_t tmp[8192]; int n = 0;
    pthread_mutex_lock(&audio_lock);
    while (audio_tail != audio_head && n + 1 < cap && n + 1 < 8192) {
        // siempre pares L/R completos: un impar intercambiaba los canales
        tmp[n++] = audio_buf[audio_tail];
        audio_tail = (audio_tail + 1) % AUDIO_CAP;
        tmp[n++] = audio_buf[audio_tail];
        audio_tail = (audio_tail + 1) % AUDIO_CAP;
    }
    pthread_mutex_unlock(&audio_lock);
    if (n) (*env)->SetShortArrayRegion(env, out, 0, n, tmp);
    return n;
}
JNIEXPORT void JNICALL Java_com_zakponeck_orangenessnes_Native_setButton(JNIEnv* env, jclass cls, jint id, jboolean p) {
    (void)env; (void)cls; if (id >= 0 && id < 16) buttons[0][id] = p ? 1 : 0;
}
JNIEXPORT void JNICALL Java_com_zakponeck_orangenessnes_Native_setButtonPort(JNIEnv* env, jclass cls, jint port, jint id, jboolean p) {
    (void)env; (void)cls; if (port >= 0 && port < 4 && id >= 0 && id < 16) buttons[port][id] = p ? 1 : 0;
}
JNIEXPORT void JNICALL Java_com_zakponeck_orangenessnes_Native_setController(JNIEnv* env, jclass cls, jint port, jint device) {
    (void)env; (void)cls; if (handle && port >= 0 && port < 8) R.set_controller_port_device((unsigned)port, (unsigned)device);
}
JNIEXPORT void JNICALL Java_com_zakponeck_orangenessnes_Native_setPointer(JNIEnv* env, jclass cls, jint x, jint y, jboolean p) {
    (void)env; (void)cls; pointer_x = x; pointer_y = y; pointer_pressed = p ? 1 : 0;
}
JNIEXPORT void JNICALL Java_com_zakponeck_orangenessnes_Native_setLightgun(JNIEnv* env, jclass cls, jint x, jint y, jboolean t, jboolean c, jboolean tb, jboolean pa) {
    (void)env; (void)cls; gun_x = x; gun_y = y;
    gun_trigger = t ? 1 : 0; gun_cursor = c ? 1 : 0; gun_turbo = tb ? 1 : 0; gun_pause = pa ? 1 : 0;
}
JNIEXPORT jbyteArray JNICALL Java_com_zakponeck_orangenessnes_Native_getSystemRam(JNIEnv* env, jclass cls) {
    (void)cls; if (!handle) return NULL;
    size_t size = R.get_memory_size(2); void* data = R.get_memory_data(2);
    if (!size || !data) return NULL;
    if (size > 1048576) size = 1048576;
    jbyteArray out = (*env)->NewByteArray(env, (jsize)size);
    (*env)->SetByteArrayRegion(env, out, 0, (jsize)size, data);
    return out;
}
JNIEXPORT void JNICALL Java_com_zakponeck_orangenessnes_Native_reset(JNIEnv* env, jclass cls) { (void)env; (void)cls; if (handle) R.reset(); }
JNIEXPORT jbyteArray JNICALL Java_com_zakponeck_orangenessnes_Native_serialize(JNIEnv* env, jclass cls) {
    (void)cls; if (!handle) return NULL;
    size_t size = R.serialize_size(); if (!size) return NULL;
    void* data = malloc(size); if (!data) return NULL;
    if (!R.serialize(data, size)) { free(data); return NULL; }
    jbyteArray out = (*env)->NewByteArray(env, (jsize)size);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize)size, data);
    free(data); return out;
}
JNIEXPORT jboolean JNICALL Java_com_zakponeck_orangenessnes_Native_unserialize(JNIEnv* env, jclass cls, jbyteArray data) {
    (void)cls; if (!handle || !data) return JNI_FALSE;
    jsize size = (*env)->GetArrayLength(env, data);
    if (size <= 0) return JNI_FALSE;
    void* buf = malloc(size); if (!buf) return JNI_FALSE;
    (*env)->GetByteArrayRegion(env, data, 0, size, buf);
    bool ok = R.unserialize(buf, size); free(buf);
    return ok ? JNI_TRUE : JNI_FALSE;
}
JNIEXPORT jbyteArray JNICALL Java_com_zakponeck_orangenessnes_Native_getSaveRam(JNIEnv* env, jclass cls) {
    (void)cls; if (!handle) return NULL;
    size_t size = R.get_memory_size(0); void* data = R.get_memory_data(0);
    if (!size || !data) return NULL;
    jbyteArray out = (*env)->NewByteArray(env, (jsize)size);
    (*env)->SetByteArrayRegion(env, out, 0, (jsize)size, data);
    return out;
}
JNIEXPORT void JNICALL Java_com_zakponeck_orangenessnes_Native_setSaveRam(JNIEnv* env, jclass cls, jbyteArray data) {
    (void)cls; if (!handle || !data) return;
    size_t size = R.get_memory_size(0); void* dst = R.get_memory_data(0);
    jsize n = (*env)->GetArrayLength(env, data);
    if (dst && size) (*env)->GetByteArrayRegion(env, data, 0, n < (jsize)size ? n : (jsize)size, dst);
}
JNIEXPORT jboolean JNICALL Java_com_zakponeck_orangenessnes_Native_setCheat(JNIEnv* env, jclass cls, jint i, jboolean on, jstring code) {
    (void)cls; if (!handle) return JNI_FALSE;
    const char* c = code ? (*env)->GetStringUTFChars(env, code, NULL) : NULL;
    if (!c || !c[0]) { if (c) (*env)->ReleaseStringUTFChars(env, code, c); return JNI_FALSE; }
    R.cheat_set((unsigned)i, on, c);
    (*env)->ReleaseStringUTFChars(env, code, c);
    return JNI_TRUE;
}
JNIEXPORT void JNICALL Java_com_zakponeck_orangenessnes_Native_resetCheats(JNIEnv* env, jclass cls) { (void)env; (void)cls; if (handle) R.cheat_reset(); }
JNIEXPORT void JNICALL Java_com_zakponeck_orangenessnes_Native_unload(JNIEnv* env, jclass cls) {
    (void)env; (void)cls;
    if (handle) { R.unload_game(); R.deinit(); dlclose(handle); handle = NULL; }
    memset(buttons, 0, sizeof(buttons)); pointer_pressed = gun_trigger = gun_cursor = gun_turbo = gun_pause = 0; gun_sent_x = 128; gun_sent_y = 120;
    pthread_mutex_lock(&audio_lock); clear_audio_locked(); pthread_mutex_unlock(&audio_lock);
}
