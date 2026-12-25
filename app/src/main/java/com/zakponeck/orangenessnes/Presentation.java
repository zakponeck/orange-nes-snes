package com.zakponeck.orangenessnes;

/** Resolución de PRESENTACIÓN (v1.6.0). Lógica pura, sin Android, para
 *  probarla en JVM (tests/PresentationTest.java).
 *
 *  Honesto: NES (FCEUmm) y SNES (bsnes-mercury) siguen dibujando en su
 *  resolución nativa (p. ej. 256x240 / 256x224; un HD pack NES o un modo
 *  hi-res SNES puede entregar un cuadro mayor). 480p/720p/1080p solo
 *  reescalan ese cuadro ya dibujado con suavizado bilineal antes de
 *  mostrarlo: no es render interno HD y no crea detalle nuevo. 1080p
 *  mueve más píxeles por fotograma y gasta más batería que 720p/480p.
 *  Original muestra el cuadro nativo sin suavizar, con escala entera
 *  (píxel perfecto) cuando la pantalla lo permite. */
public final class Presentation {
    private Presentation(){}

    public static final String PREF_KEY="presentation_mode";
    /** Por defecto 720p suave: conserva el aspecto suave que ya traía
     *  la app (filtro suave) sin imponer el gasto de 1080p. */
    public static final int DEFAULT=2;
    public static final String[] NAMES={
        "Original · píxel perfecto","480p suave","720p suave","1080p suave"};
    public static final String[] LABELS={
        "Original · píxel perfecto (sin suavizar)",
        "480p suave (bilineal · ahorra batería)",
        "720p suave (bilineal · recomendado)",
        "1080p suave (bilineal · más batería)"};
    public static final int[] HEIGHTS={0,480,720,1080};
    public static final String NOTE=
        "NES y SNES se siguen dibujando en su resolución nativa; "
        +"480p/720p/1080p solo suavizan la presentación (bilineal), "
        +"no es render interno HD. 1080p gasta más batería.";

    public static int clamp(int mode){
        return Math.max(0,Math.min(NAMES.length-1,mode));
    }
    public static int targetHeight(int mode){ return HEIGHTS[clamp(mode)]; }

    private static long pack(int w,int h){
        return ((long)w<<32)|(h&0xffffffffL);
    }
    public static int widthOf(long packed){ return (int)(packed>>32); }
    public static int heightOf(long packed){ return (int)packed; }

    /** Tamaño del cuadro intermedio de presentación, con el ancho
     *  proporcional al cuadro nativo (sin deformar). Devuelve 0 si no
     *  hace falta intermedio: modo Original, datos inválidos, o el
     *  cuadro nativo ya alcanza/supera el alto destino (HD pack NES o
     *  hi-res SNES: bajarlo y volver a subirlo perdería detalle). */
    public static long scaledSize(int frameW,int frameH,int mode){
        int target=targetHeight(mode);
        if(frameW<=0||frameH<=0||target<=0||frameH>=target)return 0;
        int w=Math.max(1,Math.round(target*(float)frameW/frameH));
        return pack(w,target);
    }

    /** Tamaño final en pantalla conservando la proporción. En Original
     *  usa escala entera (píxel perfecto: cada píxel nativo ocupa un
     *  bloque exacto) si cabe al menos 1x; si la pantalla es menor que
     *  el cuadro nativo, ajusta a la pantalla. En los modos suaves
     *  llena la pantalla conservando la proporción, como hasta ahora. */
    public static long destSize(int viewW,int viewH,int frameW,int frameH,int mode){
        if(viewW<=0||viewH<=0||frameW<=0||frameH<=0)return 0;
        if(clamp(mode)==0){
            int s=Math.min(viewW/frameW,viewH/frameH);
            if(s>=1)return pack(frameW*s,frameH*s);
        }
        float scale=Math.min((float)viewW/frameW,(float)viewH/frameH);
        return pack(Math.max(1,Math.round(frameW*scale)),
                    Math.max(1,Math.round(frameH*scale)));
    }
}
