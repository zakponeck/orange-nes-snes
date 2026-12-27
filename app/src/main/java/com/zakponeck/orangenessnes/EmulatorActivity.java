package com.zakponeck.orangenessnes;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.locks.LockSupport;

public class EmulatorActivity extends Activity {
    File rom; boolean snes, running, editMode, muted;
    // Resolución de presentación global (v1.6.0): ver Presentation.java.
    // Sustituye al antiguo filtro suave/píxel, que no se guardaba.
    int presentation=Presentation.DEFAULT;
    volatile boolean paused; // en segundo plano no emula ni suena (batería)
    volatile int dialogDepth=0; volatile boolean focusPaused=false;
    LinearLayout editBar;
    // Pausa real con menú/diálogos/editar controles (antes el juego seguía
    // corriendo detrás del menú). En multijugador no se pausa: desincroniza.
    boolean effectivePaused(){ return paused
        ||((focusPaused||dialogDepth>0||editMode)&&mpMode==0); }
    AlertDialog openDlg;
    AlertDialog showDlg(AlertDialog.Builder b){
        if(isFinishing()||isDestroyed())return null;
        // Un solo diálogo: el nuevo reemplaza al anterior (doble toque en
        // ☰ o en una opción ya no apila menús).
        if(openDlg!=null&&openDlg.isShowing())openDlg.dismiss();
        dialogDepth++; AlertDialog d=b.create(); openDlg=d;
        d.setOnDismissListener(x->{ dialogDepth=Math.max(0,dialogDepth-1);
            if(openDlg==d)openDlg=null;
            Native.clearAudio(); });
        d.show(); return d;
    }
    void clearAllButtons(){ // ningún botón queda pegado al abrir menú/pausar/rotar
        java.util.Arrays.fill(localBtn,false); remoteMask=0;
        aiming=false; aimCursor=false;
        for(PadView pv:pad.values()){ pv.pressed=false; pv.knobX=0; pv.knobY=0;
            java.util.Arrays.fill(pv.dirs,false); pv.invalidate(); }
        for(int port=0;port<4;port++)for(int i=0;i<16;i++)
            Native.setButtonPort(port,i,false);
        if(peripheral==2){ Native.setPointer(0,0,false);
            Native.setLightgun(Math.round(aimX*255),Math.round(aimY*239),
                false,false,gunTurbo,gunPause); }
    }
    double speed=1; long startedAt;
    GameView view; FrameLayout root; SharedPreferences prefs;
    int insetL,insetT,insetR,insetB; // zona segura: los controles nunca quedan bajo barras/corte
    final Map<String,PadView> pad=new LinkedHashMap<>();
    final Deque<byte[]> rewind=new ArrayDeque<>();
    int frameCount; AudioTrack audio; Thread gameThread,audioThread; Vibrator vibrator; float padSize=1f;
    int volume=100, skin=0, shader=0, padStyle=0; // por juego
    String loadError=null;
    static final String[] SKINS={"Clásica","Naranja","Neón","Retro","Monocromo","Cristal naranja","Carbono","Océano","Sakura","AMOLED"};
    static final String[] PAD_STYLES={"Redondos clásicos","Cuadrados suaves","Pastilla",
        "Cristal","Sólido retro","Palanca analógica"};
    static final String[] SHADERS={"Sin shader","CRT","LCD","Scanlines","Saturado","Viñeta"};
    // multijugador WiFi: 0=local, 1=anfitrión (P1), 2=invitado (P2)
    volatile int mpMode=0; volatile InetAddress mpPeer; DatagramSocket mpSock;
    final boolean[] localBtn=new boolean[16]; volatile int remoteMask=0;
    final Map<Integer,byte[]> stateChunks=new TreeMap<>(); volatile int stateTotal=0;
    // Periféricos por juego: 0=normal 2P, 1=multitap/Four Score 4P, 2=Zapper (NES) / Super Scope (SNES)
    int peripheral=0; boolean gunTurbo=false, gunPause=false;
    float aimX=.5f, aimY=.5f; boolean aiming=false, aimCursor=false;
    final Map<Integer,Integer> padPorts=new HashMap<>(); // mando físico -> jugador 0..3
    android.hardware.input.InputManager inputManager;
    final android.hardware.input.InputManager.InputDeviceListener padListener=
        new android.hardware.input.InputManager.InputDeviceListener(){
            public void onInputDeviceAdded(int id){}
            public void onInputDeviceChanged(int id){}
            public void onInputDeviceRemoved(int id){
                // Mando desconectado con un botón apretado: sin esto la
                // dirección/botón quedaba pegado para siempre.
                padPorts.remove(id); clearAllButtons(); } };
    // MP4
    volatile boolean recording=false; int recMode=0; // 0=MP4 1=GIF
    final List<Bitmap> recFrames=new ArrayList<>();
    static final Object LOCK=new Object();

    // kind: 0=círculo, 1=pastilla, 2=d-pad (una sola cruz), 3=círculo pequeño
    static class Def{String name;int id,kind,color;float x,y,w,h;
        Def(String n,int i,float x,float y,float w,float h,int kind,int color){
            name=n;id=i;this.x=x;this.y=y;this.w=w;this.h=h;this.kind=kind;this.color=color;}}
    static final int ORANGE=0xFFFF7A1A, LAVENDER=0xFFB9B3E6, RED=0xFFFF4B3E, YELLOW=0xFFFFC21A,
        BLUE=0xFF3E9BFF, GREEN=0xFF37C978, GREY=0xFFB8BDC7;
    List<Def> defs(){
        // Defaults por orientación: en horizontal la altura es poca y los
        // de vertical se solapaban (SELECT/START sobre B/D-PAD). Solo
        // afectan a quien no ha movido botones: lo guardado manda.
        boolean land=getResources().getConfiguration().orientation
            ==android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        List<Def> d=new ArrayList<>(Arrays.asList(
            padStyle==5?new Def("PALANCA",-3,land?.11f:.145f,land?.68f:.72f,150,150,4,LAVENDER)
                        :new Def("D-PAD",-3,land?.11f:.145f,land?.68f:.72f,142,142,2,LAVENDER),
            new Def("B",Native.B,land?.80f:(snes?.74f:.73f),land?.78f:.81f,68,68,0,snes?YELLOW:RED),
            new Def("A",Native.A,land?.915f:.885f,land?.60f:.665f,68,68,0,RED),
            new Def("SELECT",Native.SELECT,land?.42f:.385f,land?.92f:.925f,88,48,1,GREY),
            new Def("START",Native.START,land?.58f:.615f,land?.92f:.925f,88,48,1,GREY),
            new Def("☰",-1,land?.955f:.94f,land?.10f:.075f,52,52,3,LAVENDER),
            new Def("↶",-2,land?.045f:.06f,land?.10f:.075f,52,52,3,LAVENDER)));
        if(snes){ d.add(new Def("Y",Native.Y,land?.685f:.595f,land?.60f:.665f,60,60,0,GREEN));
                  d.add(new Def("X",Native.X,land?.80f:.74f,land?.42f:.52f,60,60,0,BLUE));
                  d.add(new Def("L",Native.L,land?.08f:.09f,land?.22f:.30f,84,48,1,GREY));
                  d.add(new Def("R",Native.R,land?.92f:.91f,land?.22f:.30f,84,48,1,GREY)); }
        return d;
    }
    // v11: posiciones nuevas; se descartan las del diseño cuadrado anterior.
    // Controles por juego (opcional): cada juego guarda su propio diseño;
    // si no, se comparte por sistema+orientación como hasta ahora.
    boolean padPerGame=false;
    String key(){ return (padPerGame?"v11_game_"+rom.getName()+"_":"v11_")
        +(snes?"snes_":"nes_")+(getResources().getConfiguration().orientation); }
    void togglePadPerGame(){
        if(!padPerGame){
            // Copiar el diseño actual como punto de partida del juego
            SharedPreferences.Editor e=prefs.edit();
            String from="v11_"+(snes?"snes_":"nes_")
                +getResources().getConfiguration().orientation;
            String to="v11_game_"+rom.getName()+"_"+(snes?"snes_":"nes_")
                +getResources().getConfiguration().orientation;
            for(Def d:defs()){
                // D-PAD y PALANCA comparten oculto (DIR); copiar ambas posiciones
                String[] names=(d.kind==2||d.kind==4)
                    ?new String[]{"D-PAD","PALANCA"}:new String[]{d.name};
                for(String nm:names)for(String suf:new String[]{"_x_","_y_","_s_"}){
                    String fk=from+suf+nm;
                    if(prefs.contains(fk)&&!prefs.contains(to+suf+nm))
                        e.putFloat(to+suf+nm,prefs.getFloat(fk,0f)); }
                String hk=from+"_h_"+hiddenName(d);
                if(prefs.contains(hk)&&!prefs.contains(to+"_h_"+hiddenName(d)))
                    e.putBoolean(to+"_h_"+hiddenName(d),prefs.getBoolean(hk,false));
            }
            e.apply();
        }
        padPerGame=!padPerGame;
        prefs.edit().putBoolean("pad_pergame_"+rom.getName(),padPerGame).apply();
        clearAllButtons(); buildPad();
        toast(padPerGame?"🎛 Controles solo para este juego ✓"
            :"🎛 Controles compartidos por sistema");
    }
    float dp(float v){ return v*getResources().getDisplayMetrics().density; }
    // Ocultar/mostrar botón por botón (v1.5.9): se guarda en el mismo ámbito
    // que posiciones/tamaños (key(): por juego si está activo, si no compartido
    // por sistema+orientación). D-PAD y palanca comparten clave DIR para que
    // cambiar de estilo no resucite las direcciones. El ☰ nunca se oculta:
    // es la única puerta al menú para poder mostrar los demás.
    String hiddenName(Def d){ return PadHidden.canonical(d.name,d.kind); }
    boolean isHidden(Def d){ return PadHidden.hideable(d.id)
        &&prefs.getBoolean(PadHidden.prefKey(key(),d.name,d.kind),false); }
    void setHidden(Def d,boolean h){ if(!PadHidden.hideable(d.id))return;
        prefs.edit().putBoolean(PadHidden.prefKey(key(),d.name,d.kind),h).apply(); }
    String padLabel(Def d){
        if(d.kind==4)return "Palanca analógica";
        if(d.kind==2)return "D-PAD (direcciones)";
        if(d.id==-2)return "↶ Rewind";
        if(d.name.equals("L"))return "L (hombro izquierdo)";
        if(d.name.equals("R"))return "R (hombro derecho)";
        return "Botón "+d.name;
    }
    String padScopeLabel(){
        boolean land=getResources().getConfiguration().orientation
            ==android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        return (padPerGame?"solo este juego":"compartido "+(snes?"SNES":"NES"))
            +" · "+(land?"horizontal":"vertical");
    }
    int hiddenCount(){ int n=0; for(Def d:defs())if(isHidden(d))n++; return n; }

    @Override protected void onCreate(Bundle b){
        super.onCreate(b); prefs=getSharedPreferences("orange",MODE_PRIVATE);
        presentation=Presentation.clamp(prefs.getInt(
            Presentation.PREF_KEY,Presentation.DEFAULT));
        String romPath=getIntent()==null?null:getIntent().getStringExtra("rom");
        if(romPath==null||!new File(romPath).isFile()){
            Toast.makeText(this,"Juego no encontrado",Toast.LENGTH_LONG).show();
            finish(); return; }
        rom=new File(romPath); snes=getIntent().getBooleanExtra("snes",false);
        Extras.dialogHook=open->{ if(open)dialogDepth++;
            else dialogDepth=Math.max(0,dialogDepth-1); };
        root=new FrameLayout(this); root.setBackgroundColor(Color.BLACK);
        view=new GameView(this); root.addView(view,new FrameLayout.LayoutParams(-1,-1));
        root.setOnApplyWindowInsetsListener((v,in)->{
            insetL=in.getSystemWindowInsetLeft(); insetT=in.getSystemWindowInsetTop();
            insetR=in.getSystemWindowInsetRight(); insetB=in.getSystemWindowInsetBottom();
            if(android.os.Build.VERSION.SDK_INT>=28&&in.getDisplayCutout()!=null){
                android.view.DisplayCutout cut=in.getDisplayCutout();
                insetL=Math.max(insetL,cut.getSafeInsetLeft());
                insetT=Math.max(insetT,cut.getSafeInsetTop());
                insetR=Math.max(insetR,cut.getSafeInsetRight());
                insetB=Math.max(insetB,cut.getSafeInsetBottom()); }
            if(editBar!=null){ // la barra de edición tampoco bajo el corte
                FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)editBar.getLayoutParams();
                lp.topMargin=insetT+(int)dp(8); editBar.setLayoutParams(lp); }
            layoutPad(); return in; });
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root.addOnLayoutChangeListener((v,l,t,r,bt,ol,ot,or,ob)->{
            if(r-l!=or-ol||bt-t!=ob-ot)layoutPad(); }); // rotación: controles en zona segura
        setContentView(root);
        padPerGame=prefs.getBoolean("pad_pergame_"+rom.getName(),false);
        padStyle=Math.max(0,Math.min(PAD_STYLES.length-1,
            prefs.getInt("pad_style_"+rom.getName(),0)));
        buildPad();
        if(!loadCore()){ toast(loadError!=null?loadError:"No se pudo cargar el núcleo");
            finish(); return; }
        volume=Math.max(0,Math.min(100,prefs.getInt("vol_"+rom.getName(),100)));
        // Clamp: un valor guardado fuera de rango (downgrade/respaldo ajeno)
        // cerraba el menú al indexar SKINS[skin]/SHADERS[shader].
        skin=Math.max(0,Math.min(SKINS.length-1,prefs.getInt("skin_"+rom.getName(),0)));
        shader=Math.max(0,Math.min(SHADERS.length-1,prefs.getInt("shader_"+rom.getName(),0)));
        applySkinBg();
        prefs.edit().putInt("sessions_"+rom.getName(),
            prefs.getInt("sessions_"+rom.getName(),0)+1).apply();
        Extras.unlock(this,"first"); Extras.notePlayDay(this);
        inputManager=(android.hardware.input.InputManager)
            getSystemService(INPUT_SERVICE);
        if(inputManager!=null)inputManager.registerInputDeviceListener(padListener,null);
        startedAt=System.currentTimeMillis(); running=true;
        startAudio(); startGame();
    }
    boolean loadCore(){
        File sys=new File(getFilesDir(),"system"); sys.mkdirs();
        File save=new File(getFilesDir(),"saves"); save.mkdirs();
        String lib=getApplicationInfo().nativeLibraryDir+(snes?"/libbsnes.so":"/libfceumm.so");
        synchronized(LOCK){
            if(!Native.loadCore(lib,sys.getAbsolutePath(),save.getAbsolutePath()))return false;
            byte[] romBytes;
            try{ romBytes=RomLoader.load(this,rom); }
            catch(Exception e){ loadError="No se pudo leer el juego original: "
                +e.getMessage()+" · reimpórtalo desde ☰ → Importar ROMs";
                Native.unload(); return false; }
            // Ruta del marcador: MSU-1 busca .msu/.pcm junto a la biblioteca.
            if(!Native.loadGameBytes(rom.getAbsolutePath(),romBytes)){
                Native.unload(); return false; }
            peripheral=Math.max(0,Math.min(2,prefs.getInt("peripheral_"+rom.getName(),0)));
            applyPeripheral();
            File sav=new File(save,MainActivity.base(rom)+".sav");
            if(sav.isFile()) try{ Native.setSaveRam(readAll(sav)); }catch(Exception ignored){}
            applyCheats();
        }
        return true;
    }
    String peripheralName(){
        if(peripheral==1)return snes?"Multitap 4 jugadores":"Four Score 4 jugadores";
        if(peripheral==2)return snes?"Super Scope táctil":"Zapper táctil";
        return "Normal 2 jugadores";
    }
    void applyPeripheral(){
        // IDs libretro: joypad=1, gamepad NES=513, Zapper=258, multitap SNES=257, Super Scope=260
        if(snes){
            Native.setController(0,1);
            Native.setController(1,peripheral==1?257:peripheral==2?260:1);
        }else{
            Native.setController(0,513);
            Native.setController(1,peripheral==2?258:513);
            Native.setController(2,peripheral==1?513:0);
            Native.setController(3,peripheral==1?513:0);
        }
        if(peripheral!=0)Extras.unlock(this,"peripheral");
    }
    void pickPeripheral(){
        String[] opts={"🎮 Normal · 2 jugadores",
            snes?"👥 Multitap · hasta 4 mandos":"👥 Four Score · hasta 4 mandos",
            snes?"🎯 Super Scope · toca la pantalla para apuntar/disparar":"🎯 Zapper · toca la pantalla para apuntar/disparar"};
        showDlg(new AlertDialog.Builder(this).setTitle("Periférico · "+(snes?"SNES":"NES"))
            .setSingleChoiceItems(opts,peripheral,(d,w)->{
                peripheral=w; prefs.edit().putInt("peripheral_"+rom.getName(),w).apply();
                synchronized(LOCK){applyPeripheral();Native.reset();}
                d.dismiss();
                toast(peripheralName()+" ✓"+(w==1?" · conecta mandos Bluetooth/USB":w==2?" · toca la imagen; 2º dedo = cursor (Scope)":""));
            }));
    }
    String packStatus(){
        if(snes){
            File dir=rom.getParentFile(); int pcm=0; boolean msu=false;
            File[] fs=dir==null?null:dir.listFiles();
            if(fs!=null)for(File f:fs){String n=f.getName().toLowerCase(Locale.ROOT);
                if(n.equals((MainActivity.base(rom)+".msu").toLowerCase(Locale.ROOT)))msu=true;
                if(n.endsWith(".pcm"))pcm++;}
            return msu?"MSU-1 detectado ✓ · "+pcm+" pistas .pcm junto a la ROM"
                :"Sin MSU-1: importa el .msu y sus .pcm con el mismo nombre base que la ROM (biblioteca → mantén pulsado el juego).";
        }
        File hires=new File(getFilesDir(),"system/HdPacks/"+MainActivity.base(rom)+"/hires.txt");
        return hires.isFile()?"HD pack detectado ✓ (hires.txt) · se aplica al abrir el juego"
            :"Sin HD pack: impórtalo desde la biblioteca (mantén pulsado el juego → Importar HD pack ZIP).";
    }
    void buildPad(){
        for(PadView old:pad.values()) root.removeView(old); pad.clear();
        float alpha=prefs.getFloat("pad_alpha",.92f);
        for(Def d:defs()){
            PadView btn=new PadView(this,d);
            boolean hidden=isHidden(d);
            // Oculto jugando = GONE: no se ve ni intercepta toques. En
            // Editar controles se ve fantasma (tocarlo lo muestra) y
            // conserva su posición/tamaño guardados.
            btn.ghost=hidden&&editMode;
            btn.setVisibility(hidden&&!editMode?View.GONE:View.VISIBLE);
            btn.setAlpha(btn.ghost?1f:alpha);
            btn.setContentDescription(d.id==-1?"Menú del juego"
                :padLabel(d)+(btn.ghost?", oculto, toca para mostrarlo":""));
            btn.setFocusable(true);
            float x=prefs.getFloat(key()+"_x_"+d.name,d.x), y=prefs.getFloat(key()+"_y_"+d.name,d.y);
            float sc=prefs.getFloat(key()+"_s_"+d.name,1f);
            btn.setTag(new float[]{x,y,sc,d.id});
            pad.put(d.name,btn); root.addView(btn);
        }
        if(editMode&&editBar!=null)root.bringChildToFront(editBar);
        padSize=prefs.getFloat("pad_size",1f); root.post(this::layoutPad);
    }
    void layoutPad(){
        int W=root.getWidth(),H=root.getHeight(); if(W==0)return;
        float global=padSize;
        for(Map.Entry<String,PadView> e:pad.entrySet()){
            PadView btn=e.getValue(); float[] t=(float[])btn.getTag();
            // mínimo táctil 48dp aunque el usuario reduzca el tamaño visual
            int w=Math.max(Math.round(dp(48)),Math.round(dp(btn.def.w)*t[2]*global));
            int h=Math.max(Math.round(dp(48)),Math.round(dp(btn.def.h)*t[2]*global));
            int availW=Math.max(1,W-insetL-insetR), availH=Math.max(1,H-insetT-insetB);
            w=Math.min(w,availW); h=Math.min(h,availH);
            // SELECT/START nunca se solapan en vertical estrecho.
            if(btn.def.name.equals("SELECT")||btn.def.name.equals("START"))
                w=Math.min(w,Math.max(Math.round(dp(48)),Math.round(availW*.21f)));
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(w,h);
            // sin recorte: siempre dentro de la zona segura visible
            lp.leftMargin=clamp(Math.round(t[0]*W-w/2f),insetL,Math.max(insetL,W-insetR-w));
            lp.topMargin=clamp(Math.round(t[1]*H-h/2f),insetT,Math.max(insetT,H-insetB-h));
            btn.setLayoutParams(lp);
        }
        // SELECT/START nunca se solapan, ni tras moverlos/redimensionarlos:
        // si se cruzan se separan a izquierda/derecha dentro de la zona segura.
        PadView sel=pad.get("SELECT"), sta=pad.get("START");
        // Si uno está oculto jugando, el visible conserva su sitio exacto.
        if(sel!=null&&sta!=null
                &&sel.getVisibility()==View.VISIBLE
                &&sta.getVisibility()==View.VISIBLE){
            FrameLayout.LayoutParams a=(FrameLayout.LayoutParams)sel.getLayoutParams();
            FrameLayout.LayoutParams b=(FrameLayout.LayoutParams)sta.getLayoutParams();
            boolean overlapX=a.leftMargin<b.leftMargin+b.width
                &&b.leftMargin<a.leftMargin+a.width;
            boolean overlapY=a.topMargin<b.topMargin+b.height
                &&b.topMargin<a.topMargin+a.height;
            if(overlapX&&overlapY){
                int mid=(a.leftMargin+a.width/2+b.leftMargin+b.width/2)/2;
                a.leftMargin=clamp(mid-a.width-Math.round(dp(4)),insetL,
                    Math.max(insetL,W-insetR-a.width));
                b.leftMargin=clamp(mid+Math.round(dp(4)),insetL,
                    Math.max(insetL,W-insetR-b.width));
                if(a.leftMargin+a.width>b.leftMargin){ // pantalla muy estrecha
                    a.leftMargin=insetL;
                    b.leftMargin=Math.max(insetL,W-insetR-b.width); }
                sel.setLayoutParams(a); sta.setLayoutParams(b);
            }
        }
    }
    static int clamp(int v,int a,int b){return Math.max(a,Math.min(b,v));}
    float lastX,lastY,lastDist,editDownX,editDownY; long editDownAt;
    boolean editMoved; Runnable pendingHide;
    final Handler uiHandler=new Handler(Looper.getMainLooper());
    void cancelPendingHide(){ if(pendingHide!=null){
        uiHandler.removeCallbacks(pendingHide); pendingHide=null; } }
    boolean editTouch(Def d,PadView btn,MotionEvent ev){
        float[] t=(float[])btn.getTag();
        if(ev.getPointerCount()==2){
            cancelPendingHide(); editMoved=true;
            float dist=(float)Math.hypot(ev.getX(0)-ev.getX(1),ev.getY(0)-ev.getY(1));
            if(ev.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN)lastDist=dist;
            else if(lastDist>0){ t[2]=Math.max(.55f,Math.min(1.9f,t[2]*dist/lastDist)); lastDist=dist;
                savePad(d,t); layoutPad(); }
            return true;
        }
        int act=ev.getActionMasked();
        if(act==MotionEvent.ACTION_DOWN){
            lastX=editDownX=ev.getRawX(); lastY=editDownY=ev.getRawY();
            editDownAt=System.currentTimeMillis(); editMoved=false;
            // Mantener pulsado un botón visible lo oculta (menos el ☰).
            if(!btn.ghost&&d.id!=-1){
                cancelPendingHide();
                pendingHide=()->{ pendingHide=null;
                    if(!editMode||editMoved)return;
                    setHidden(d,true); clearAllButtons(); buildPad();
                    toast("🙈 "+padLabel(d)+" oculto · toca su fantasma para mostrarlo"); };
                uiHandler.postDelayed(pendingHide,550);
            }
        }
        else if(act==MotionEvent.ACTION_MOVE){
            if(Math.hypot(ev.getRawX()-editDownX,ev.getRawY()-editDownY)>dp(12)){
                editMoved=true; cancelPendingHide(); }
            t[0]+=(ev.getRawX()-lastX)/Math.max(1,root.getWidth());
            t[1]+=(ev.getRawY()-lastY)/Math.max(1,root.getHeight());
            t[0]=Math.max(0,Math.min(1,t[0])); t[1]=Math.max(0,Math.min(1,t[1]));
            lastX=ev.getRawX(); lastY=ev.getRawY(); savePad(d,t); layoutPad();
        }
        else if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){
            cancelPendingHide();
            // Toque corto al fantasma (sin arrastrar) lo muestra en su sitio.
            if(act==MotionEvent.ACTION_UP&&btn.ghost&&!editMoved
                    &&System.currentTimeMillis()-editDownAt<600){
                setHidden(d,false); buildPad();
                toast("👁 "+padLabel(d)+" visible ✓");
            }
        }
        return true;
    }

    /** Control táctil dibujado a mano: redondo/pastilla, translúcido, con borde. */
    class PadView extends View{
        final Def def; boolean pressed, ghost; // ghost=oculto visto en edición
        float knobX=0,knobY=0; // palanca analógica -1..1
        final boolean[] dirs=new boolean[4]; // arriba, abajo, izquierda, derecha
        final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG), stroke=new Paint(Paint.ANTI_ALIAS_FLAG),
                    text=new Paint(Paint.ANTI_ALIAS_FLAG), shadow=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF rect=new RectF(); final Path cross=new Path(), arrowPath=new Path();
        final Paint.FontMetrics fm=new Paint.FontMetrics(); // sin asignaciones por dibujo
        PadView(Context c,Def d){ super(c); def=d;
            stroke.setStyle(Paint.Style.STROKE); text.setColor(Color.WHITE);
            text.setTypeface(Typeface.create(Typeface.DEFAULT,Typeface.BOLD));
            text.setTextAlign(Paint.Align.CENTER); shadow.setColor(Color.argb(90,0,0,0));
        }
        int skinColor(int c){
            if(padStyle==4)return snes?(c==GREY?0xFF8B7BC7:c==RED?0xFFB388FF:
                c==YELLOW?0xFFFFD54F:c==BLUE?0xFF64B5F6:c==GREEN?0xFF81C784:0xFFB39DDB)
                :(c==GREY?0xFF9E9E9E:0xFFE53935);
            if(skin==1)return ORANGE;
            if(skin==2)return c==RED?0xFFFF2E88:c==YELLOW?0xFF00E5FF:c==BLUE?0xFF7C4DFF:c==GREEN?0xFF00FF9D:0xFF00E5FF;
            if(skin==3)return c==GREY?0xFFC9A86A:0xFFB5522A;
            if(skin==4)return 0xFFDDDDDD;
            if(skin==5)return ORANGE;
            if(skin==6)return 0xFF9AA3B2;
            if(skin==7)return c==RED?0xFF38BDF8:c==YELLOW?0xFF22D3EE:c==BLUE?0xFF2563EB:c==GREEN?0xFF2DD4BF:0xFF7DD3FC;
            if(skin==8)return c==RED?0xFFF472B6:c==YELLOW?0xFFFBCFE8:c==BLUE?0xFFC084FC:c==GREEN?0xFFF9A8D4:0xFFF5D0FE;
            if(skin==9)return 0xFFFFFFFF;
            return c;
        }
        int withAlpha(int color,int a){ return Color.argb(a,Color.red(color),Color.green(color),Color.blue(color)); }
        @Override protected void onDraw(Canvas cv){
            if(ghost){ // fantasma en edición: tenue con ✕, tocarlo lo muestra
                int sc=cv.saveLayerAlpha(0,0,getWidth(),getHeight(),95);
                drawPad(cv); cv.restoreToCount(sc);
                stroke.setColor(0xFFFF7A1A); stroke.setStrokeWidth(dp(3));
                float m=dp(10);
                cv.drawLine(m,m,getWidth()-m,getHeight()-m,stroke);
                cv.drawLine(getWidth()-m,m,m,getHeight()-m,stroke);
                return;
            }
            drawPad(cv);
        }
        void drawPad(Canvas cv){
            float w=getWidth(),h=getHeight(),cx=w/2f,cy=h/2f;
            float inset=dp(3), r=Math.min(w,h)/2f-inset;
            if(def.kind==2){ drawDpad(cv,w,h); return; }
            if(def.kind==4){ drawStick(cv,w,h); return; }
            // Estilos: 0 redondo, 1 cuadrado suave, 2 pastilla,
            // 3 cristal translúcido, 4 sólido retro, 5 palanca (kind 4).
            boolean square=padStyle==1, pill=padStyle==2||def.kind==1;
            float corner=square?dp(16):pill?h/2f:0;
            shadow.setColor(Color.argb(70,0,0,0));
            if(square||pill) cv.drawRoundRect(inset,dp(5),w-inset,h-dp(1),corner,corner,shadow);
            else cv.drawCircle(cx,cy+dp(2.5f),r,shadow);
            int restAlpha=padStyle==3?38:padStyle==4?235:96;
            fill.setColor(pressed?withAlpha(skinColor(def.color),padStyle==3?170:235)
                :padStyle==4?withAlpha(skinColor(def.color),restAlpha)
                :Color.argb(restAlpha,24,26,34));
            stroke.setColor(withAlpha(skinColor(def.color),pressed?255:padStyle==3?235:190));
            stroke.setStrokeWidth(dp(padStyle==3?3:2));
            if(square||pill){
                rect.set(inset,inset,w-inset,h-inset);
                cv.drawRoundRect(rect,corner,corner,fill);
                cv.drawRoundRect(rect,corner,corner,stroke);
            }else{
                cv.drawCircle(cx,cy,r,fill);
                cv.drawCircle(cx,cy,r,stroke);
                stroke.setColor(Color.argb(padStyle==3?110:45,255,255,255));
                stroke.setStrokeWidth(dp(1.2f));
                cv.drawCircle(cx,cy,r-dp(4),stroke);
            }
            float ts=def.kind==1?Math.min(h*.34f,dp(17)):Math.min(w,h)*(def.kind==3?.42f:.40f);
            text.setTextSize(ts);
            float tw=text.measureText(def.name), maxTw=w-dp(12);
            if(tw>maxTw&&tw>0)text.setTextSize(ts*maxTw/tw); // texto completo, sin recorte
            text.setShadowLayer(dp(2),0,dp(1),Color.argb(160,0,0,0));
            text.getFontMetrics(fm);
            cv.drawText(def.name,cx,cy-(fm.ascent+fm.descent)/2f,text);
            text.clearShadowLayer();
        }
        void drawStick(Canvas cv,float w,float h){
            float cx=w/2f,cy=h/2f,base=Math.min(w,h)/2f-dp(4);
            shadow.setColor(Color.argb(70,0,0,0));
            cv.drawCircle(cx,cy+dp(3),base,shadow);
            fill.setColor(Color.argb(72,24,26,34)); cv.drawCircle(cx,cy,base,fill);
            stroke.setColor(withAlpha(skinColor(def.color),210));
            stroke.setStrokeWidth(dp(2.5f)); cv.drawCircle(cx,cy,base,stroke);
            stroke.setColor(Color.argb(60,255,255,255)); stroke.setStrokeWidth(dp(1.2f));
            cv.drawCircle(cx,cy,base*.62f,stroke);
            float kx=cx+knobX*base*.52f, ky=cy+knobY*base*.52f, kr=base*.42f;
            boolean active=dirs[0]||dirs[1]||dirs[2]||dirs[3];
            fill.setColor(withAlpha(skinColor(def.color),active?235:185));
            cv.drawCircle(kx,ky,kr,fill);
            stroke.setColor(Color.argb(220,255,255,255)); stroke.setStrokeWidth(dp(2));
            cv.drawCircle(kx,ky,kr,stroke);
            fill.setColor(Color.argb(90,255,255,255));
            cv.drawCircle(kx-kr*.3f,ky-kr*.3f,kr*.28f,fill);
        }
        void drawDpad(Canvas cv,float w,float h){
            float cx=w/2f,cy=h/2f,arm=Math.min(w,h)*.34f,half=arm/2f;
            float l=dp(3),t=dp(3),r=w-dp(3),b=h-dp(3);
            float rad=padStyle==1?dp(7):padStyle==2?arm/2f:dp(14);
            if(padStyle==2){ // cuatro botones redondos separados
                float off=Math.min(w,h)*.335f, br=arm*.52f;
                float[][] pos={{cx,cy-off},{cx,cy+off},{cx-off,cy},{cx+off,cy}};
                for(int i=0;i<4;i++){
                    fill.setColor(dirs[i]?withAlpha(skinColor(def.color),225)
                        :Color.argb(96,24,26,34));
                    cv.drawCircle(pos[i][0],pos[i][1],br,fill);
                    stroke.setColor(withAlpha(skinColor(def.color),200));
                    stroke.setStrokeWidth(dp(2));
                    cv.drawCircle(pos[i][0],pos[i][1],br,stroke);
                }
                fill.setColor(Color.argb(225,255,255,255));
                float a=arm*.26f;
                arrow(cv,cx,cy-off,0,a); arrow(cv,cx,cy+off,1,a);
                arrow(cv,cx-off,cy,2,a); arrow(cv,cx+off,cy,3,a);
                return;
            }
            cross.reset();
            cross.moveTo(cx-half+rad,t);
            cross.lineTo(cx+half-rad,t); cross.quadTo(cx+half,t,cx+half,t+rad);
            cross.lineTo(cx+half,cy-half); cross.lineTo(r-rad,cy-half);
            cross.quadTo(r,cy-half,r,cy-half+rad);
            cross.lineTo(r,cy+half-rad); cross.quadTo(r,cy+half,r-rad,cy+half);
            cross.lineTo(cx+half,cy+half); cross.lineTo(cx+half,b-rad);
            cross.quadTo(cx+half,b,cx+half-rad,b);
            cross.lineTo(cx-half+rad,b); cross.quadTo(cx-half,b,cx-half,b-rad);
            cross.lineTo(cx-half,cy+half); cross.lineTo(l+rad,cy+half);
            cross.quadTo(l,cy+half,l,cy+half-rad);
            cross.lineTo(l,cy-half+rad); cross.quadTo(l,cy-half,l+rad,cy-half);
            cross.lineTo(cx-half,cy-half); cross.lineTo(cx-half,t+rad);
            cross.quadTo(cx-half,t,cx-half+rad,t); cross.close();
            shadow.setColor(Color.argb(70,0,0,0));
            cv.save(); cv.translate(0,dp(2.5f)); cv.drawPath(cross,shadow); cv.restore();
            fill.setColor(padStyle==4?withAlpha(skinColor(def.color),225)
                :Color.argb(padStyle==3?42:104,24,26,34)); cv.drawPath(cross,fill);
            // brazo pulsado en naranja
            fill.setColor(withAlpha(skinColor(def.color),200));
            if(dirs[0])cv.drawRoundRect(cx-half,t,cx+half,cy,rad,rad,fill);
            if(dirs[1])cv.drawRoundRect(cx-half,cy,cx+half,b,rad,rad,fill);
            if(dirs[2])cv.drawRoundRect(l,cy-half,cx,cy+half,rad,rad,fill);
            if(dirs[3])cv.drawRoundRect(cx,cy-half,r,cy+half,rad,rad,fill);
            stroke.setColor(withAlpha(skinColor(def.color),200)); stroke.setStrokeWidth(dp(2));
            cv.drawPath(cross,stroke);
            fill.setColor(Color.argb(70,255,255,255));
            cv.drawCircle(cx,cy,arm*.20f,fill);
            // flechas
            fill.setColor(Color.argb(225,255,255,255));
            float a=arm*.30f, off=Math.min(w,h)*.335f;
            arrow(cv,cx,cy-off,0,a); arrow(cv,cx,cy+off,1,a);
            arrow(cv,cx-off,cy,2,a); arrow(cv,cx+off,cy,3,a);
        }
        void arrow(Canvas cv,float x,float y,int dir,float a){
            Path p=arrowPath; p.reset();
            if(dir==0){p.moveTo(x,y-a);p.lineTo(x-a*.8f,y+a*.7f);p.lineTo(x+a*.8f,y+a*.7f);}
            else if(dir==1){p.moveTo(x,y+a);p.lineTo(x-a*.8f,y-a*.7f);p.lineTo(x+a*.8f,y-a*.7f);}
            else if(dir==2){p.moveTo(x-a,y);p.lineTo(x+a*.7f,y-a*.8f);p.lineTo(x+a*.7f,y+a*.8f);}
            else{p.moveTo(x+a,y);p.lineTo(x-a*.7f,y-a*.8f);p.lineTo(x-a*.7f,y+a*.8f);}
            p.close(); cv.drawPath(p,fill);
        }
        void setDirs(boolean up,boolean down,boolean left,boolean right){
            int[] ids={Native.UP,Native.DOWN,Native.LEFT,Native.RIGHT};
            boolean[] now={up,down,left,right}; boolean changed=false;
            for(int i=0;i<4;i++) if(dirs[i]!=now[i]){dirs[i]=now[i];setBtn(ids[i],now[i]);changed=true;}
            if(changed)invalidate(); // sin redibujar en cada MOVE si la dirección no cambió
        }
        @Override public boolean onTouchEvent(MotionEvent ev){
            if(editMode) return editTouch(def,this,ev);
            int act=ev.getActionMasked();
            if(def.kind==4){ // palanca analógica: knob sigue el dedo
                if(act==MotionEvent.ACTION_DOWN||act==MotionEvent.ACTION_MOVE){
                    float dx=(ev.getX()-getWidth()/2f)/(getWidth()/2f);
                    float dy=(ev.getY()-getHeight()/2f)/(getHeight()/2f);
                    float len=(float)Math.hypot(dx,dy);
                    if(len>1){dx/=len;dy/=len;}
                    knobX=dx; knobY=dy;
                    boolean was=dirs[0]||dirs[1]||dirs[2]||dirs[3];
                    setDirs(dy<-.35f,dy>.35f,dx<-.35f,dx>.35f);
                    if(!was&&(dirs[0]||dirs[1]||dirs[2]||dirs[3]))vibrate();
                    invalidate();
                }else if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){
                    knobX=0; knobY=0; setDirs(false,false,false,false); invalidate();
                }
                return true;
            }
            if(def.kind==2){
                if(act==MotionEvent.ACTION_DOWN||act==MotionEvent.ACTION_MOVE){
                    float dx=ev.getX()-getWidth()/2f, dy=ev.getY()-getHeight()/2f;
                    float dead=Math.min(getWidth(),getHeight())*.14f;
                    boolean was=dirs[0]||dirs[1]||dirs[2]||dirs[3];
                    setDirs(dy<-dead,dy>dead,dx<-dead,dx>dead);
                    if(!was&&(dirs[0]||dirs[1]||dirs[2]||dirs[3]))vibrate();
                }else if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL)
                    setDirs(false,false,false,false);
                return true;
            }
            if(def.id==-1){ if(act==MotionEvent.ACTION_DOWN){pressed=true;invalidate();
                    // el UP llega al diálogo, no aquí: sin esto ☰ quedaba pegado
                    menu(); pressed=false; invalidate(); }
                else if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){pressed=false;invalidate();}
                return true; }
            if(def.id==-2){ if(act==MotionEvent.ACTION_DOWN){pressed=true;invalidate();
                    doRewind(); pressed=false; invalidate(); }
                else if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){pressed=false;invalidate();}
                return true; }
            if(act==MotionEvent.ACTION_DOWN){pressed=true;invalidate();
                setBtn(def.id,true);vibrate();}
            else if(act==MotionEvent.ACTION_MOVE){
                boolean inside=ev.getX()>=-dp(18)&&ev.getX()<=getWidth()+dp(18)
                    &&ev.getY()>=-dp(18)&&ev.getY()<=getHeight()+dp(18);
                if(pressed!=inside){pressed=inside;invalidate();setBtn(def.id,inside);}
            }
            else if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){
                pressed=false;invalidate();setBtn(def.id,false);}
            return true;
        }
    }
    int localPort(){ return mpMode==2?1:0; }
    void setBtn(int id,boolean pressed){
        if(id<0||id>=16)return; localBtn[id]=pressed;
        Native.setButtonPort(localPort(),id,pressed);
    }
    int localMask(){ int m=0; for(int i=0;i<16;i++)if(localBtn[i])m|=1<<i; return m; }
    void applyRemoteMask(int mask){
        int port=mpMode==1?1:0;
        for(int i=0;i<16;i++)Native.setButtonPort(port,i,((mask>>i)&1)!=0);
    }
    void applySkinBg(){
        int[] bg={Color.BLACK,Color.rgb(26,14,4),Color.rgb(4,6,26),Color.rgb(24,18,10),Color.rgb(16,16,16),Color.rgb(32,16,4),Color.rgb(10,11,14),Color.rgb(2,18,32),Color.rgb(34,12,24),Color.BLACK};
        if(root!=null)root.setBackgroundColor(bg[Math.max(0,Math.min(skin,bg.length-1))]);
    }
    void savePad(Def d,float[] t){ prefs.edit()
        .putFloat(key()+"_x_"+d.name,t[0]).putFloat(key()+"_y_"+d.name,t[1])
        .putFloat(key()+"_s_"+d.name,t[2]).apply(); }
    void vibrate(){ if(vibrator==null)vibrator=(Vibrator)getSystemService(VIBRATOR_SERVICE);
        if(vibrator!=null)vibrator.vibrate(VibrationEffect.createOneShot(15,VibrationEffect.DEFAULT_AMPLITUDE)); }

    void startGame(){
        gameThread=new Thread(()->{
            // Ritmo real del núcleo: NTSC ~60.099 fps, PAL ~50.007 fps.
            // Antes era fijo a 60: los juegos PAL iban ~20% rápidos y el
            // audio se desbordaba/quedaba corto.
            double fps=Native.fps(); if(!(fps>30&&fps<80))fps=60;
            long period=(long)(1_000_000_000.0/fps);
            int rewindEvery=Math.max(60,(int)Math.round(fps*3));
            long next=System.nanoTime();
            while(running){
                if(effectivePaused()){ try{Thread.sleep(50);}catch(Exception ignored){}
                    next=System.nanoTime(); continue; }
                int frames=speed>=4?4:speed>=2?2:1;
                synchronized(LOCK){
                    for(int i=0;i<frames;i++)Native.runFrame();
                    frameCount+=frames;
                    if(frameCount%rewindEvery<frames){ // rewind cada ~3 s reales
                        byte[] s=Native.serialize();
                        if(s!=null){ rewind.addLast(s); while(rewind.size()>10)rewind.removeFirst(); }
                    }
                }
                view.postInvalidate();
                next+=(long)(period/Math.min(speed,1.0));
                long wait=next-System.nanoTime();
                if(wait>0)LockSupport.parkNanos(wait); // preciso, sin truncar a ms
                else if(wait<-period*4)next=System.nanoTime(); // sin espiral de catch-up
            }
        }); gameThread.start();
    }
    void startAudio(){
        int rate=Math.max(8000,Native.sampleRate());
        int min=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_16BIT);
        audio=new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(Math.max(min,16384)).build();
        audio.play();
        audioThread=new Thread(()->{ short[] buf=new short[4096];
            short[] out=new short[8192];
            while(running){
                if(effectivePaused()){ Native.clearAudio();
                    try{Thread.sleep(50);}catch(Exception ignored){} continue; }
                int n=Native.drainAudio(buf); // pares L/R completos
                if(n<=0){ try{Thread.sleep(5);}catch(Exception ignored){} continue; }
                if(muted)continue; // drenar y descartar: sin acumular retraso
                // Velocidad ≠1: el núcleo genera más/menos audio por segundo.
                // Decimar (2x/4x) o duplicar (0.5x) pares mantiene tiempo real
                // sin que el buffer crezca hasta sonar con ~0.7 s de retraso.
                int m=0;
                if(speed>=2){ int step=speed>=4?4:2;
                    for(int i=0;i+1<n;i+=2*step){out[m++]=buf[i];out[m++]=buf[i+1];}
                }else if(speed<1){
                    for(int i=0;i+1<n&&m+3<out.length;i+=2){
                        out[m++]=buf[i];out[m++]=buf[i+1];
                        out[m++]=buf[i];out[m++]=buf[i+1]; }
                }else{ System.arraycopy(buf,0,out,0,n); m=n; }
                if(volume<100)for(int i=0;i<m;i++)out[i]=(short)(out[i]*volume/100);
                if(m>0&&audio!=null){
                    int wrote=audio.write(out,0,m);
                    if(wrote<0)try{Thread.sleep(20);}catch(Exception ignored){}
                }
            }
        }); audioThread.start();
    }
    class GameView extends View{
        final ByteBuffer buf=ByteBuffer.allocateDirect(2048*2048*2).order(ByteOrder.nativeOrder());
        final Paint framePaint=new Paint(); // reutilizado: sin asignaciones por fotograma
        final Paint crossPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF dest=new RectF();
        // Cuadro intermedio de presentación (480p/720p/1080p suave),
        // reutilizado: sin asignaciones por fotograma.
        final Paint presentPaint=new Paint(Paint.FILTER_BITMAP_FLAG);
        final RectF presentDst=new RectF();
        Bitmap presentBmp; Canvas presentCanvas;
        final ColorMatrixColorFilter satFilter; // creado una vez, no por fotograma
        Bitmap bmp; int bw,bh;
        { ColorMatrix cm=new ColorMatrix(); cm.setSaturation(1.6f);
          satFilter=new ColorMatrixColorFilter(cm); }
        GameView(Context c){super(c);}
        @Override protected void onDraw(Canvas cv){
            cv.drawColor(Color.BLACK);
            int wh; synchronized(LOCK){ buf.rewind(); wh=Native.copyFrame(buf); }
            int w=wh&0xffff,h=(wh>>16)&0xffff; if(w==0||h==0)return;
            if(bmp==null||bw!=w||bh!=h){bmp=Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565);bw=w;bh=h;}
            buf.rewind(); buf.limit(w*h*2); bmp.copyPixelsFromBuffer(buf);
            long ds=Presentation.destSize(getWidth(),getHeight(),w,h,presentation);
            if(ds==0)return;
            float dw=Presentation.widthOf(ds),dh=Presentation.heightOf(ds);
            float x=(getWidth()-dw)/2,y=(getHeight()-dh)/2;
            // Presentación suave: reescalar el cuadro nativo ya dibujado
            // a 480p/720p/1080p bilineal en un bitmap reutilizado. No es
            // render interno HD. Original (o cuadro ya mayor, HD pack /
            // hi-res) se dibuja directo; Original sin suavizar y con
            // escala entera (píxel perfecto, ver Presentation.destSize).
            Bitmap shown=bmp;
            // Suave siempre bilineal al mostrar (también si el cuadro
            // nativo ya supera el destino y va directo); Original no.
            boolean filter=presentation>0;
            long ss=Presentation.scaledSize(w,h,presentation);
            if(ss!=0){
                int sw=Presentation.widthOf(ss),sh=Presentation.heightOf(ss);
                if(presentBmp==null||presentBmp.getWidth()!=sw
                        ||presentBmp.getHeight()!=sh){
                    presentBmp=Bitmap.createBitmap(sw,sh,Bitmap.Config.RGB_565);
                    presentCanvas=new Canvas(presentBmp);
                }
                presentDst.set(0,0,sw,sh);
                presentCanvas.drawBitmap(bmp,null,presentDst,presentPaint);
                shown=presentBmp;
            }
            Paint p=framePaint; p.reset(); p.setFilterBitmap(filter);
            if(shader==4)p.setColorFilter(satFilter);
            dest.set(x,y,x+dw,y+dh);
            cv.drawBitmap(shown,null,dest,p);
            if(peripheral==2){ // mira Zapper / Super Scope
                Paint cp=crossPaint;
                cp.setColor(aiming?Color.YELLOW:Color.argb(200,255,255,255));
                cp.setStyle(Paint.Style.STROKE); cp.setStrokeWidth(dp(2));
                float cx=x+aimX*dw, cy=y+aimY*dh, r=dp(16);
                cv.drawCircle(cx,cy,r,cp);
                cv.drawLine(cx-r-dp(6),cy,cx-r+dp(4),cy,cp);
                cv.drawLine(cx+r-dp(4),cy,cx+r+dp(6),cy,cp);
                cv.drawLine(cx,cy-r-dp(6),cx,cy-r+dp(4),cp);
                cv.drawLine(cx,cy+r-dp(4),cx,cy+r+dp(6),cp);
                cp.setStyle(Paint.Style.FILL); cv.drawCircle(cx,cy,dp(2.5f),cp);
            }
            drawShader(cv,x,y,dw,dh);
            int recEvery=recMode==1?6:4, recMax=recMode==1?50:150;
            if(recording&&(frameCount%recEvery==0)&&recFrames.size()<recMax){
                try{recFrames.add(bmp.copy(Bitmap.Config.ARGB_8888,false));}catch(Exception ignored){}
                if(recFrames.size()>=recMax)stopRecording();
            }
        }
        @Override public boolean onTouchEvent(MotionEvent ev){
            if(peripheral!=2)return false;
            int act=ev.getActionMasked();
            if(act==MotionEvent.ACTION_DOWN||act==MotionEvent.ACTION_MOVE
                    ||act==MotionEvent.ACTION_POINTER_DOWN||act==MotionEvent.ACTION_POINTER_UP){
                float x=ev.getX(0),y=ev.getY(0);
                if(dest.width()>0&&dest.height()>0){
                    aimX=Math.max(0,Math.min(1,(x-dest.left)/dest.width()));
                    aimY=Math.max(0,Math.min(1,(y-dest.top)/dest.height()));
                }
                aiming=true; aimCursor=ev.getPointerCount()>1;
                pushAim(true);
                return true;
            }
            if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){
                aiming=false; aimCursor=false; pushAim(false); return true;
            }
            return true;
        }
    }
    void pushAim(boolean trigger){
        if(snes)Native.setLightgun(Math.round(aimX*255),Math.round(aimY*239),
            trigger,aimCursor,gunTurbo,gunPause);
        else Native.setPointer(Math.round((aimX*2-1)*32767),Math.round((aimY*2-1)*32767),trigger);
        view.postInvalidate();
    }
    final Paint shaderPaint=new Paint();
    Bitmap shaderBmp; int shaderBmpW,shaderBmpH,shaderBmpKind=-1;
    void drawShader(Canvas cv,float x,float y,float dw,float dh){
        if(shader==0||shader==4)return;
        int iw=Math.max(1,Math.round(dw)), ih=Math.max(1,Math.round(dh));
        // Overlay pre-renderizado una vez por tamaño/shader (antes: cientos de
        // rectángulos por fotograma en CRT/LCD/scanlines = tirones y batería)
        if(shaderBmp==null||shaderBmpW!=iw||shaderBmpH!=ih||shaderBmpKind!=shader){
            if(shaderBmp!=null)shaderBmp.recycle();
            shaderBmp=Bitmap.createBitmap(iw,ih,Bitmap.Config.ARGB_8888);
            shaderBmpW=iw; shaderBmpH=ih; shaderBmpKind=shader;
            Canvas oc=new Canvas(shaderBmp); Paint sp=new Paint();
            if(shader==1||shader==3){ // CRT / scanlines
                sp.setColor(Color.argb(shader==1?70:100,0,0,0));
                float step=Math.max(3,ih/120f);
                for(float yy=0;yy<ih;yy+=step)oc.drawRect(0,yy,iw,yy+step/2,sp);
                if(shader==1){ sp.setColor(Color.argb(28,255,0,80));
                    for(float xx=0;xx<iw;xx+=6)oc.drawRect(xx,0,xx+2,ih,sp); }
            } else if(shader==2){ // LCD rejilla
                sp.setColor(Color.argb(60,0,0,0));
                float sx=Math.max(3,iw/160f), sy=Math.max(3,ih/144f);
                for(float xx=0;xx<iw;xx+=sx)oc.drawRect(xx,0,xx+1,ih,sp);
                for(float yy=0;yy<ih;yy+=sy)oc.drawRect(0,yy,iw,yy+1,sp);
            } else if(shader==5){ // viñeta
                sp.setShader(new RadialGradient(iw/2f,ih/2f,Math.max(iw,ih)*.72f,
                    Color.TRANSPARENT,Color.argb(170,0,0,0),Shader.TileMode.CLAMP));
                oc.drawRect(0,0,iw,ih,sp);
            }
        }
        shaderPaint.reset();
        cv.drawBitmap(shaderBmp,x,y,shaderPaint);
    }
    void menu(){
        clearAllButtons(); Native.clearAudio();
        String[] items={"💾 Guardar estado","📂 Cargar estado","↺ Reiniciar juego","↶ Rewind (30 s)","🎮 Editar controles",
            "🧩 Cheats","⏩ Velocidad: "+speed+"x",muted?"🔊 Activar sonido":"🔇 Silenciar",
            "🔊 Volumen del juego: "+volume+"%",
            "🖥 Resolución: "+Presentation.NAMES[presentation],
            "🎨 Skin: "+SKINS[skin],"🕹 Estilo de controles: "+PAD_STYLES[padStyle],"✨ Shader: "+SHADERS[shader],
            "👥 Multijugador WiFi"+(mpMode==1?" (anfitrión P1)":mpMode==2?" (invitado P2)":""),
            recording?"⏹ Detener grabación":"🎬 Grabar MP4 (10 s)",
            "🎞 Grabar GIF (5 s)",
            padPerGame?"🎛 Controles: solo este juego ✓":"🎛 Controles: compartidos (toca = por juego)",
            "🎯 Periférico: "+peripheralName(),
            snes?"💿 MSU-1: estado":"🖼 HD pack: estado",
            "🏅 RetroAchievements",
            "📝 Notas y guía","📷 Captura","Salir"};
        showDlg(new AlertDialog.Builder(this).setTitle(MainActivity.base(rom)+" · "+(snes?"SNES":"NES"))
            .setItems(items,(d,w)->{
                if(w==0)slots(true); else if(w==1)slots(false); else if(w==3)doRewind();
                else if(w==4)editControls(); else if(w==5)cheats();
                else if(w==6){speed=speed>=4?.5:speed*2;toast("Velocidad "+speed+"x");}
                else if(w==7)muted=!muted;
                else if(w==8)volumeDialog();
                else if(w==9)pickPresentation();
                else if(w==10)pickSkin();
                else if(w==11)pickPadStyle();
                else if(w==12)pickShader();
                else if(w==13)multiplayer();
                else if(w==14){if(recording)stopRecording();else startRecording(0);}
                else if(w==15){if(recording)stopRecording();else startRecording(1);}
                else if(w==16)togglePadPerGame();
                else if(w==17)pickPeripheral();
                else if(w==18)showDlg(new AlertDialog.Builder(this)
                    .setTitle(snes?"💿 MSU-1":"🖼 HD pack").setMessage(packStatus())
                    .setPositiveButton("OK",null));
                else if(w==19)Extras.raPanel(this,rom);
                else if(w==20)Extras.notes(this,rom);
                else if(w==21)screenshot();
                else if(w==2)confirmReset();
                else finish();
            }));
    }

    void confirmReset(){
        showDlg(new AlertDialog.Builder(this).setTitle("Reiniciar juego")
            .setMessage("El juego vuelve a empezar desde cero sin cerrar la app. "
                +"Tu partida guardada (.sav) y tus estados guardados se conservan, "
                +"pero el progreso no guardado se pierde.")
            .setPositiveButton("Reiniciar",(d,w)->{
                synchronized(LOCK){
                    rewind.clear(); clearAllButtons(); Native.clearAudio();
                    Native.reset();
                }
                toast("Juego reiniciado");
            })
            .setNegativeButton("Cancelar",null));
    }
    void volumeDialog(){
        SeekBar sb=new SeekBar(this); sb.setMax(100); sb.setProgress(volume); sb.setMinimumHeight((int)dp(52));
        showDlg(new AlertDialog.Builder(this).setTitle("🔊 Volumen de "+MainActivity.base(rom)).setView(sb)
            .setPositiveButton("Guardar",(d,w)->{volume=sb.getProgress();muted=false;
                prefs.edit().putInt("vol_"+rom.getName(),volume).apply();
                toast("Volumen "+volume+"%");})
            .setNegativeButton("Cancelar",null));
    }
    void pickSkin(){
        showDlg(new AlertDialog.Builder(this).setTitle("🎨 Skin").setItems(SKINS,(d,w)->{
            skin=w; prefs.edit().putInt("skin_"+rom.getName(),skin).apply();
            applySkinBg(); buildPad(); toast("Skin "+SKINS[skin]);}));
    }
    void pickPadStyle(){
        showDlg(new AlertDialog.Builder(this).setTitle("🕹 Estilo de controles")
            .setSingleChoiceItems(PAD_STYLES,padStyle,(d,w)->{
                padStyle=w; prefs.edit().putInt("pad_style_"+rom.getName(),padStyle).apply();
                clearAllButtons(); buildPad(); d.dismiss();
                toast("Controles: "+PAD_STYLES[padStyle]);}));
    }
    void pickPresentation(){
        showDlg(new AlertDialog.Builder(this)
            .setTitle("🖥 Resolución de presentación")
            .setSingleChoiceItems(Presentation.LABELS,presentation,(d,w)->{
                presentation=w;
                prefs.edit().putInt(Presentation.PREF_KEY,w).apply();
                d.dismiss(); view.invalidate(); // aplicado al momento
                toast("Resolución: "+Presentation.NAMES[w]+" · "+Presentation.NOTE);
            }));
    }
    void pickShader(){
        showDlg(new AlertDialog.Builder(this).setTitle("✨ Shader").setItems(SHADERS,(d,w)->{
            shader=w; prefs.edit().putInt("shader_"+rom.getName(),shader).apply();
            toast("Shader "+SHADERS[shader]);}));
    }
    void startRecording(){ startRecording(0); }
    void startRecording(int mode){
        recMode=mode; recFrames.clear(); recording=true;
        toast(mode==1?"🎞 Grabando GIF… (5 s)":"🎬 Grabando MP4… (10 s)");
    }
    void stopRecording(){
        if(!recording)return; recording=false;
        List<Bitmap> frames=new ArrayList<>(recFrames); recFrames.clear();
        if(frames.size()<2){toast("Grabación muy corta");return;}
        final int mode=recMode;
        toast(mode==1?"Creando GIF…":"Codificando MP4…");
        new Thread(()->{
            File dir=new File(getExternalFilesDir(null),"capturas"); dir.mkdirs();
            File f=new File(dir,MainActivity.base(rom)+"-"+System.currentTimeMillis()
                +(mode==1?".gif":".mp4"));
            boolean ok=mode==1?GifEncoder.encode(frames,10,f)
                :Mp4Encoder.encode(frames,15,f);
            if(!ok||f.length()==0)f.delete();
            runOnUiThread(()->{ if(ok&&f.isFile()){Extras.unlock(this,"shot");
                toast((mode==1?"GIF: ":"MP4: ")+f.getAbsolutePath());}
                else toast(mode==1?"GIF falló":"MP4 falló"); });
        }).start();
    }
    // ---------- Multijugador WiFi (mismo juego en ambos teléfonos) ----------
    String localIp(){
        try{ Enumeration<NetworkInterface> ifs=NetworkInterface.getNetworkInterfaces();
            while(ifs.hasMoreElements()){ NetworkInterface ni=ifs.nextElement();
                if(!ni.isUp()||ni.isLoopback())continue;
                Enumeration<InetAddress> addrs=ni.getInetAddresses();
                while(addrs.hasMoreElements()){ InetAddress a=addrs.nextElement();
                    if(a instanceof Inet4Address&&a.isSiteLocalAddress())return a.getHostAddress(); } }
        }catch(Exception ignored){}
        return "?";
    }
    void multiplayer(){
        if(mpMode!=0){
            showDlg(new AlertDialog.Builder(this).setTitle("👥 Multijugador WiFi")
                .setMessage(mpMode==1?"Eres anfitrión (P1). Invitado: "+(mpPeer==null?"esperando…":mpPeer.getHostAddress())
                    :"Eres invitado (P2). Anfitrión: "+(mpPeer==null?"?":mpPeer.getHostAddress()))
                .setPositiveButton("Seguir",null)
                .setNegativeButton("Salir del multijugador",(d,w)->stopMp()));
            return;
        }
        showDlg(new AlertDialog.Builder(this).setTitle("👥 Multijugador WiFi")
            .setMessage("Ambos deben abrir el MISMO juego. Mismo WiFi, sin internet ni servidor.")
            .setItems(new String[]{"Crear sala (soy P1) — mi IP: "+localIp(),
                "Unirme con IP del anfitrión (soy P2)"},(d,w)->{
                if(w==0)startMp(1,null);
                else{
                    EditText e=new EditText(this); e.setMinHeight((int)dp(52));
                    e.setHint("IP del anfitrión, ej. 192.168.1.50");
                    showDlg(new AlertDialog.Builder(this).setTitle("Unirme").setView(e)
                        .setPositiveButton("Conectar",(dd,ww)->startMp(2,e.getText().toString().trim()))
                        .setNegativeButton("Cancelar",null));
                }
            }));
    }
    void startMp(int mode,String hostIp){
        if(mode==2&&(hostIp==null||hostIp.isEmpty())){
            toast("Escribe la IP del anfitrión"); return; }
        try{
            mpSock=new DatagramSocket(47633); mpSock.setSoTimeout(500);
            mpMode=mode;
            if(mode==2)mpPeer=InetAddress.getByName(hostIp);
            toast(mode==1?"Sala creada: dile tu IP "+localIp():"Conectando a "+hostIp+"…");
            new Thread(this::mpLoop).start();
            new Thread(this::mpSendLoop).start();
        }catch(Exception e){ mpMode=0; mpPeer=null;
            if(mpSock!=null){mpSock.close();mpSock=null;}
            toast("Multijugador falló: "+e.getMessage()); }
    }
    void stopMp(){
        mpMode=0; mpPeer=null;
        if(mpSock!=null){mpSock.close();mpSock=null;}
        for(int i=0;i<16;i++){Native.setButtonPort(0,i,localBtn[i]);Native.setButtonPort(1,i,false);}
        toast("Multijugador detenido");
    }
    void mpSend(byte[] data){
        if(mpSock==null||mpPeer==null)return;
        try{ mpSock.send(new DatagramPacket(data,data.length,mpPeer,47633)); }catch(Exception ignored){}
    }
    void mpSendLoop(){
        long lastSync=0;
        while(mpMode!=0&&running){
            try{
                if(paused){ Thread.sleep(200); continue; } // fondo: sin red ni batería
                if(mpMode==2&&mpPeer!=null)mpSend(new byte[]{'H'});
                int m=localMask();
                mpSend(new byte[]{'I',(byte)(m&0xff),(byte)((m>>8)&0xff)});
                // anfitrión resincroniza estado cada 30 s para corregir desync
                if(mpMode==1&&mpPeer!=null&&System.currentTimeMillis()-lastSync>30000){
                    lastSync=System.currentTimeMillis(); sendState();
                }
                Thread.sleep(33);
            }catch(Exception ignored){}
        }
    }
    void sendState(){
        byte[] s; synchronized(LOCK){s=Native.serialize();}
        if(s==null)return;
        int chunk=1000,total=(s.length+chunk-1)/chunk;
        for(int i=0;i<total;i++){
            int len=Math.min(chunk,s.length-i*chunk);
            byte[] pkt=new byte[5+len]; pkt[0]='S';
            pkt[1]=(byte)(i&0xff); pkt[2]=(byte)((i>>8)&0xff);
            pkt[3]=(byte)(total&0xff); pkt[4]=(byte)((total>>8)&0xff);
            System.arraycopy(s,i*chunk,pkt,5,len); mpSend(pkt);
        }
    }
    void mpLoop(){
        byte[] buf=new byte[2048];
        while(mpMode!=0&&running){
            try{
                if(paused){ Thread.sleep(200); continue; }
                DatagramPacket pkt=new DatagramPacket(buf,buf.length);
                mpSock.receive(pkt);
                if(mpMode==1&&mpPeer==null){
                    mpPeer=pkt.getAddress();
                    runOnUiThread(()->{Extras.unlock(this,"multi");
                        toast("👥 Invitado conectado: "+mpPeer.getHostAddress());});
                    sendState();
                }
                byte[] d=pkt.getData(); int len=pkt.getLength();
                if(len>=3&&d[0]=='I'){
                    int mask=(d[1]&0xff)|((d[2]&0xff)<<8);
                    if(mask!=remoteMask){remoteMask=mask;applyRemoteMask(mask);}
                } else if(mpMode==2&&len>5&&d[0]=='S'){
                    int idx=(d[1]&0xff)|((d[2]&0xff)<<8);
                    int total=(d[3]&0xff)|((d[4]&0xff)<<8);
                    // Validar índices: un paquete dañado/ajeno con idx fuera
                    // de rango cerraba la app (get(i) null) o inflaba memoria.
                    if(total<=0||total>2048||idx<0||idx>=total)continue;
                    synchronized(stateChunks){
                        if(total!=stateTotal){stateChunks.clear();stateTotal=total;}
                        stateChunks.put(idx,Arrays.copyOfRange(d,5,len));
                        if(stateChunks.size()==total){
                            ByteArrayOutputStream bos=new ByteArrayOutputStream();
                            boolean complete=true;
                            for(int i=0;i<total;i++){byte[] part=stateChunks.get(i);
                                if(part==null){complete=false;break;} bos.write(part);}
                            if(!complete){stateChunks.clear();stateTotal=0;continue;}
                            stateChunks.clear(); stateTotal=0;
                            boolean okSync;
                            synchronized(LOCK){okSync=Native.unserialize(bos.toByteArray());}
                            if(okSync)runOnUiThread(()->{Extras.unlock(this,"multi");
                                toast("👥 Sincronizado con anfitrión");});
                        }
                    }
                }
            }catch(SocketTimeoutException ignored){}
            catch(Exception e){ if(mpMode!=0)try{Thread.sleep(200);}catch(Exception ignored2){} }
        }
    }
    File stateDir(){File f=new File(getFilesDir(),"states/"+MainActivity.base(rom));f.mkdirs();return f;}
    void slots(boolean save){
        String[] names=new String[10];
        for(int i=0;i<10;i++){File f=new File(stateDir(),(i+1)+".state");
            names[i]="Slot "+(i+1)+(f.isFile()?" · "+new Date(f.lastModified()):" · vacío");}
        showDlg(new AlertDialog.Builder(this).setTitle(save?"Guardar estado":"Cargar estado")
            .setItems(names,(d,w)->{
                File f=new File(stateDir(),(w+1)+".state");
                try{
                    if(save){ byte[] s; synchronized(LOCK){s=Native.serialize();}
                        if(s==null||s.length==0){toast("El núcleo no pudo guardar");return;}
                        writeAll(f,s); saveThumb(w+1); Extras.unlock(this,"state"); toast("Guardado slot "+(w+1)); }
                    else if(f.isFile()){ boolean ok;
                        synchronized(LOCK){ok=Native.unserialize(readAll(f));}
                        if(ok){ Native.clearAudio(); toast("Cargado slot "+(w+1)); }
                        else toast("Ese estado no se pudo cargar (dañado o de otro juego)"); }
                    else toast("Slot vacío");
                }catch(Exception e){toast("Error: "+e.getMessage());}
            }));
    }
    void saveThumb(int slot){
        try{ if(view.bmp!=null) try(OutputStream o=new FileOutputStream(
            new File(stateDir(),slot+".png"))){view.bmp.compress(Bitmap.CompressFormat.PNG,100,o);} }
        catch(Exception ignored){}
    }
    void doRewind(){
        byte[] s=rewind.pollLast();
        if(s==null){toast("Rewind aún sin datos");return;}
        boolean ok; synchronized(LOCK){ok=Native.unserialize(s);}
        if(ok){Native.clearAudio();toast("↶ Rewind");}
        else toast("Rewind no se pudo aplicar");
    }
    // Filas Ocultar/Mostrar uno por uno; se aplica al instante y se guarda
    // en el ámbito actual (padScopeLabel). Restaurar no toca posición/tamaño.
    void addHideRows(LinearLayout col){
        TextView head=new TextView(this);
        head.setText("👁 Ocultar / mostrar botones (uno por uno)");
        head.setTextSize(16); head.setPadding(0,(int)dp(14),0,(int)dp(4));
        col.addView(head);
        TextView note=new TextView(this);
        note.setText("Se guarda para: "+padScopeLabel()+". El botón ☰ siempre "
            +"queda visible para abrir el menú. Un botón oculto no se ve ni "
            +"recibe toques jugando; en «Mover botones» se ve fantasma y "
            +"tocarlo lo muestra en su mismo sitio.");
        note.setTextSize(13); note.setPadding(0,0,0,(int)dp(8));
        col.addView(note);
        List<Runnable> refreshers=new ArrayList<>();
        Button showAll=new Button(this);
        for(Def d:defs()){
            if(d.id==-1)continue; // ☰ siempre visible
            LinearLayout row=new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding((int)dp(10),(int)dp(4),(int)dp(6),(int)dp(4));
            android.graphics.drawable.GradientDrawable bg=
                new android.graphics.drawable.GradientDrawable();
            bg.setColor(0xFF24222E); bg.setCornerRadius(dp(14));
            bg.setStroke((int)dp(1),0xFF4A4560); row.setBackground(bg);
            TextView label=new TextView(this); label.setTextColor(Color.WHITE);
            label.setTextSize(15);
            row.addView(label,new LinearLayout.LayoutParams(0,-2,1f));
            Button toggle=new Button(this); toggle.setAllCaps(false);
            toggle.setMinHeight((int)dp(48)); toggle.setMinWidth((int)dp(104));
            row.addView(toggle);
            LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);
            rp.bottomMargin=(int)dp(6); col.addView(row,rp);
            Runnable refresh=()->{ boolean h=isHidden(d);
                label.setText((h?"○ ":"● ")+padLabel(d)+(h?" · oculto":""));
                toggle.setText(h?"👁 Mostrar":"🙈 Ocultar");
                showAll.setEnabled(hiddenCount()>0); };
            refreshers.add(refresh);
            toggle.setOnClickListener(v->{
                boolean h=!isHidden(d); setHidden(d,h);
                clearAllButtons(); buildPad(); refresh.run();
                toast(h?"🙈 "+padLabel(d)+" oculto":"👁 "+padLabel(d)+" visible ✓");
            });
            refresh.run();
        }
        showAll.setText("👁 Mostrar todos los botones");
        showAll.setAllCaps(false); showAll.setMinHeight((int)dp(52));
        showAll.setEnabled(hiddenCount()>0);
        showAll.setOnClickListener(v->{
            for(Def d:defs())if(d.id!=-1)setHidden(d,false);
            clearAllButtons(); buildPad();
            for(Runnable r:refreshers)r.run();
            toast("👁 Todos los botones visibles ✓");
        });
        col.addView(showAll);
    }
    void hideShowDialog(){
        LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int)dp(16),(int)dp(4),(int)dp(16),(int)dp(8));
        addHideRows(col);
        ScrollView sv=new ScrollView(this); sv.addView(col);
        showDlg(new AlertDialog.Builder(this)
            .setTitle("👁 Ocultar / mostrar botones").setView(sv)
            .setPositiveButton("Listo ✓",null));
    }
    void editControls(){
        // Antes el diálogo modal bloqueaba arrastrar los botones y "Listo"
        // apagaba el modo edición: mover/redimensionar era imposible.
        LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int)dp(16),(int)dp(4),(int)dp(16),(int)dp(8));
        TextView t=new TextView(this); t.setText("Tamaño general"); col.addView(t);
        SeekBar size=new SeekBar(this); size.setMax(100); size.setMinimumHeight((int)dp(52));
        size.setProgress((int)(prefs.getFloat("pad_size",1)*50)); col.addView(size);
        TextView t2=new TextView(this); t2.setText("Opacidad"); col.addView(t2);
        SeekBar alpha=new SeekBar(this); alpha.setMax(100); alpha.setMinimumHeight((int)dp(52));
        alpha.setProgress((int)(prefs.getFloat("pad_alpha",.92f)*100)); col.addView(alpha);
        addHideRows(col);
        ScrollView sv=new ScrollView(this); sv.addView(col);
        showDlg(new AlertDialog.Builder(this).setTitle("Editar controles").setView(sv)
            .setPositiveButton("Mover botones",(d,w)->{
                prefs.edit().putFloat("pad_size",Math.max(.5f,size.getProgress()/50f))
                    .putFloat("pad_alpha",Math.max(.2f,alpha.getProgress()/100f)).apply();
                buildPad(); enterEditMode(); })
            .setNeutralButton("Restablecer posiciones",(d,w)->{
                resetPadPositions(); buildPad(); enterEditMode(); })
            .setNegativeButton("Cancelar",null));
    }
    void resetPadPositions(){
        // Solo posiciones/tamaños: lo oculto se restaura en 👁 Mostrar,
        // para no resucitar botones que el usuario quitó a propósito.
        SharedPreferences.Editor e=prefs.edit();
        for(String k:new ArrayList<>(prefs.getAll().keySet()))
            if(k.startsWith(key()+"_x_")||k.startsWith(key()+"_y_")
                ||k.startsWith(key()+"_s_"))e.remove(k);
        e.apply();
    }
    void enterEditMode(){
        editMode=true; clearAllButtons(); Native.clearAudio();
        buildPad(); // los ocultos pasan a fantasma ✕ editable
        if(editBar==null){
            editBar=new LinearLayout(this); editBar.setOrientation(LinearLayout.VERTICAL);
            editBar.setGravity(Gravity.CENTER_HORIZONTAL);
            editBar.setPadding((int)dp(10),(int)dp(6),(int)dp(10),(int)dp(4));
            editBar.setBackgroundColor(Color.argb(225,27,25,37));
            TextView hint=new TextView(this);
            hint.setText("Arrastra · pellizca = tamaño · mantén pulsado = ocultar"
                +" · toca el fantasma ✕ = mostrar");
            hint.setTextColor(Color.WHITE); hint.setTextSize(13);
            hint.setGravity(Gravity.CENTER); hint.setMaxWidth((int)dp(360));
            editBar.addView(hint,new LinearLayout.LayoutParams(-2,-2));
            LinearLayout row=new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            Button hideBtn=new Button(this); hideBtn.setText("👁 Botones");
            hideBtn.setAllCaps(false); hideBtn.setMinHeight((int)dp(48));
            hideBtn.setOnClickListener(v->hideShowDialog());
            row.addView(hideBtn);
            Button reset=new Button(this); reset.setText("Restablecer");
            reset.setAllCaps(false); reset.setMinHeight((int)dp(48));
            reset.setOnClickListener(v->{ resetPadPositions(); buildPad(); });
            row.addView(reset);
            Button done=new Button(this); done.setText("Listo ✓");
            done.setAllCaps(false); done.setMinHeight((int)dp(48));
            done.setOnClickListener(v->exitEditMode());
            row.addView(done);
            editBar.addView(row);
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,
                Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            lp.topMargin=insetT+(int)dp(8);
            root.addView(editBar,lp);
        }
        editBar.setVisibility(View.VISIBLE); root.bringChildToFront(editBar);
        toast("Juego en pausa mientras editas");
    }
    void exitEditMode(){
        editMode=false; cancelPendingHide(); clearAllButtons();
        if(editBar!=null)editBar.setVisibility(View.GONE);
        buildPad();
    }
    List<String> cheatList(){
        String s=prefs.getString("cheats_"+rom.getName(),"");
        return s.isEmpty()?new ArrayList<>():new ArrayList<>(Arrays.asList(s.split("\n")));
    }
    void applyCheats(){
        Native.resetCheats(); int i=0;
        for(String c:cheatList()){
            String[] p=c.split("::",2); if(p.length<2)continue;
            boolean on=!p[0].startsWith("!");
            Native.setCheat(i++,on,p[1].trim());
        }
    }
    void cheats(){
        List<String> list=cheatList();
        String[] names=new String[list.size()+1];
        for(int i=0;i<list.size();i++)names[i]=(list.get(i).startsWith("!")?"○ ":"● ")+list.get(i).replaceFirst("^!","");
        names[list.size()]="＋ Agregar cheat";
        showDlg(new AlertDialog.Builder(this).setTitle(snes?"Cheats SNES (Game Genie / Pro Action Replay)":"Cheats NES (Game Genie)")
            .setItems(names,(d,w)->{
                if(w==list.size()){
                    EditText e=new EditText(this); e.setMinHeight((int)dp(52)); e.setHint("Nombre:: CÓDIGO");
                    showDlg(new AlertDialog.Builder(this).setTitle("Nuevo cheat").setView(e)
                        .setPositiveButton("Agregar",(dd,ww)->{
                            String v=e.getText().toString().trim();
                            if(!v.contains("::"))v="Cheat:: "+v;
                            if(v.split("::",2)[1].trim().isEmpty()){
                                toast("Escribe el código del cheat"); return; }
                            list.add(v); saveCheats(list); cheats(); })
                        .setNegativeButton("Cancelar",null));
                } else {
                    String c=list.get(w);
                    list.set(w,c.startsWith("!")?c.substring(1):"!"+c);
                    saveCheats(list); cheats();
                }
            }));
    }
    void saveCheats(List<String> list){
        prefs.edit().putString("cheats_"+rom.getName(),String.join("\n",list)).apply(); Extras.unlock(this,"cheat");
        synchronized(LOCK){applyCheats();}
    }
    void screenshot(){
        try{
            if(view.bmp==null){toast("Captura falló: aún no hay imagen");return;}
            File dir=new File(getExternalFilesDir(null),"capturas"); dir.mkdirs();
            File f=new File(dir,MainActivity.base(rom)+"-"+System.currentTimeMillis()+".png");
            boolean ok;
            try(OutputStream o=new FileOutputStream(f)){
                ok=view.bmp.compress(Bitmap.CompressFormat.PNG,100,o); }
            if(!ok||f.length()==0){ f.delete(); toast("Captura falló"); return; }
            Extras.unlock(this,"shot"); toast("Captura: "+f.getAbsolutePath());
        }catch(Exception e){toast("Captura falló");}
    }
    static byte[] readAll(File f) throws IOException {
        try(InputStream in=new FileInputStream(f)){
            ByteArrayOutputStream b=new ByteArrayOutputStream(); byte[] buf=new byte[8192]; int n;
            while((n=in.read(buf))>0)b.write(buf,0,n); return b.toByteArray(); }
    }
    static void writeAll(File f,byte[] data) throws IOException {
        // Atómico: temporal en la misma carpeta + rename. Un corte a mitad
        // nunca deja el estado/.sav anterior truncado.
        File dir=f.getParentFile(); dir.mkdirs();
        File tmp=new File(dir,f.getName()+".tmp-"+System.nanoTime());
        try{
            try(FileOutputStream o=new FileOutputStream(tmp)){
                o.write(data); o.flush(); o.getFD().sync(); }
            if(tmp.length()!=data.length)throw new IOException("escritura incompleta");
            if(!tmp.renameTo(f)){
                // rename sobre existente puede fallar en algunos FS
                File bak=new File(dir,f.getName()+".bak-"+System.nanoTime());
                boolean movedOld=!f.exists()||f.renameTo(bak);
                if(!movedOld||!tmp.renameTo(f)){
                    if(movedOld&&bak.exists()&&!f.exists())bak.renameTo(f);
                    throw new IOException("no se pudo reemplazar "+f.getName()); }
                bak.delete();
            }
        }finally{ if(tmp.exists())tmp.delete(); }
    }
    void saveRam(){
        try{ byte[] s; synchronized(LOCK){s=Native.getSaveRam();}
            if(s!=null&&s.length>0)writeAll(new File(getFilesDir(),
                "saves/"+MainActivity.base(rom)+".sav"),s);
        }catch(Exception ignored){}
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    int padPort(KeyEvent ev){
        int dev=ev.getDeviceId();
        if(dev<=0)return localPort();
        Integer p=padPorts.get(dev);
        if(p==null){ p=Math.min(3,padPorts.size()); padPorts.put(dev,p);
            toast("Mando físico = jugador "+(p+1)); }
        return p;
    }
    @Override public boolean onKeyDown(int code,KeyEvent ev){
        Integer id=keyMap(code);
        if(id!=null){Native.setButtonPort(padPort(ev),id,true);return true;}
        return super.onKeyDown(code,ev);
    }
    @Override public boolean onKeyUp(int code,KeyEvent ev){
        Integer id=keyMap(code);
        if(id!=null){Native.setButtonPort(padPort(ev),id,false);return true;}
        return super.onKeyUp(code,ev);
    }
    @Override public boolean onGenericMotionEvent(MotionEvent ev){
        if((ev.getSource()&InputDevice.SOURCE_JOYSTICK)==0)
            return super.onGenericMotionEvent(ev);
        int port=padPorts.containsKey(ev.getDeviceId())?padPorts.get(ev.getDeviceId()):localPort();
        float hx=ev.getAxisValue(MotionEvent.AXIS_HAT_X), hy=ev.getAxisValue(MotionEvent.AXIS_HAT_Y);
        float ax=ev.getAxisValue(MotionEvent.AXIS_X), ay=ev.getAxisValue(MotionEvent.AXIS_Y);
        float x=Math.abs(hx)>.5f?hx:ax, y=Math.abs(hy)>.5f?hy:ay;
        Native.setButtonPort(port,Native.LEFT,x<-.45f);
        Native.setButtonPort(port,Native.RIGHT,x>.45f);
        Native.setButtonPort(port,Native.UP,y<-.45f);
        Native.setButtonPort(port,Native.DOWN,y>.45f);
        return true;
    }
    Integer keyMap(int c){
        switch(c){
            case KeyEvent.KEYCODE_DPAD_UP:return Native.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:return Native.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT:return Native.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:return Native.RIGHT;
            case KeyEvent.KEYCODE_BUTTON_A: case KeyEvent.KEYCODE_Z:return Native.A;
            case KeyEvent.KEYCODE_BUTTON_B: case KeyEvent.KEYCODE_X:return Native.B;
            case KeyEvent.KEYCODE_BUTTON_X:return Native.X;
            case KeyEvent.KEYCODE_BUTTON_Y:return Native.Y;
            case KeyEvent.KEYCODE_BUTTON_L1:return Native.L;
            case KeyEvent.KEYCODE_BUTTON_R1:return Native.R;
            case KeyEvent.KEYCODE_BUTTON_START: case KeyEvent.KEYCODE_ENTER:return Native.START;
            case KeyEvent.KEYCODE_BUTTON_SELECT:return Native.SELECT;
            default:return null;
        }
    }
    @Override public void onWindowFocusChanged(boolean has){
        super.onWindowFocusChanged(has);
        focusPaused=!has; // cortina/diálogo/otra ventana: pausa y sin botones pegados
        if(!has)clearAllButtons();
    }
    @Override protected void onResume(){
        super.onResume(); paused=false; startedAt=System.currentTimeMillis();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Native.clearAudio(); // sin ráfaga de audio viejo al volver
        if(audio!=null)try{audio.pause();audio.flush();audio.play();}
            catch(Exception ignored){}
        layoutPad();
    }
    @Override protected void onPause(){
        super.onPause(); paused=true; // no emular/sonar en segundo plano
        if(rom==null)return; // juego no encontrado: nada que guardar
        clearAllButtons(); Native.clearAudio();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(audio!=null)try{audio.pause();audio.flush();}catch(Exception ignored){}
        if(running)saveRam();
        // startedAt=0 si el núcleo no cargó: antes sumaba la fecha entera
        // como tiempo jugado y las estadísticas salían absurdas.
        long played=startedAt>0?Math.max(0,System.currentTimeMillis()-startedAt):0;
        long t=prefs.getLong("time_"+rom.getName(),0)+played;
        prefs.edit().putLong("time_"+rom.getName(),t).apply(); startedAt=System.currentTimeMillis();
        long totalAll=0; for(Map.Entry<String,?> e:prefs.getAll().entrySet())
            if(e.getKey().startsWith("time_")&&e.getValue() instanceof Long)totalAll+=(Long)e.getValue();
        if(totalAll>=600000)Extras.unlock(this,"ten");
        if(totalAll>=3600000)Extras.unlock(this,"hour");
    }
    @Override protected void onDestroy(){
        running=false; paused=true; Extras.dialogHook=null; cancelPendingHide();
        if(openDlg!=null&&openDlg.isShowing())openDlg.dismiss();
        openDlg=null;
        if(rom==null){ super.onDestroy(); return; }
        if(inputManager!=null)try{inputManager.unregisterInputDeviceListener(padListener);}
            catch(Exception ignored){}
        clearAllButtons(); if(mpMode!=0)stopMp();
        if(audio!=null)try{audio.pause();audio.flush();}catch(Exception ignored){}
        if(gameThread!=null)gameThread.interrupt();
        if(audioThread!=null)audioThread.interrupt();
        try{ if(gameThread!=null)gameThread.join(2000); }catch(Exception ignored){}
        try{ if(audioThread!=null)audioThread.join(1000); }catch(Exception ignored){}
        boolean threadsDead=(gameThread==null||!gameThread.isAlive())
            &&(audioThread==null||!audioThread.isAlive());
        saveRam(); // con los hilos detenidos: nadie toca el núcleo al descargar
        // Si un hilo sigue vivo dentro del núcleo, descargar cerraría la
        // app; mejor dejar el núcleo cargado (el proceso lo limpia).
        if(threadsDead)synchronized(LOCK){Native.unload();}
        if(audio!=null){try{audio.stop();}catch(Exception ignored){} audio.release();}
        super.onDestroy();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration c){
        super.onConfigurationChanged(c); clearAllButtons(); buildPad();
        if(editBar!=null&&editMode)root.bringChildToFront(editBar);
    }
}
