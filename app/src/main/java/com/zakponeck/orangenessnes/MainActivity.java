package com.zakponeck.orangenessnes;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.LruCache;
import android.net.Uri;
import android.os.*;
import android.util.Base64;
import android.provider.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

public class MainActivity extends Activity {
    static final int REQ_IMPORT=1, REQ_SCAN=2, REQ_COVER=3, REQ_EXPORT=4, REQ_IMPORT_ZIP=5, REQ_PATCH=6, REQ_MSU=7, REQ_HDPACK=8;
    static final String[] EXT={".nes",".fds",".unf",".unif",".sfc",".smc",".fig",".swc",".bs"};
    List<File> games=new ArrayList<>(), shown=new ArrayList<>();
    String filter="Todos"; File coverTarget;
    EditText search; ListView list; TextView status; SharedPreferences prefs;
    BaseAdapter adapter; final List<Button> chipBtns=new ArrayList<>();
    // Barra lateral deslizable compacta + ROM recien importada visible
    Shell shell; LinearLayout drawer, contentRoot; View scrim; boolean drawerOpen=false; int drawerW;
    final List<String> lastImported=new ArrayList<>(); String highlightName=null;
    // Carátulas en caché (antes se decodificaba/creaba un bitmap 300x380 por fila y por refresco)
    final LruCache<String,Bitmap> coverCache=new LruCache<String,Bitmap>(8*1024*1024){
        protected int sizeOf(String k,Bitmap b){return b.getByteCount();}};
    // Metadatos por juego calculados una vez por refresco (antes: disco en cada fila al hacer scroll)
    final Map<String,String> metaCache=new HashMap<>();
    // v1.5.2: sin disco ni prefs por fila; todo se calcula en el refresco (hilo fondo)
    final Map<String,Long> coverStamp=new HashMap<>();
    final Map<String,String> nameLower=new HashMap<>();
    final Set<String> favNames=new HashSet<>();
    final Handler ui=new Handler(Looper.getMainLooper());
    final java.util.concurrent.ExecutorService coverExec=
        java.util.concurrent.Executors.newFixedThreadPool(2);
    final Set<String> coverLoading=Collections.synchronizedSet(new HashSet<>());
    int refreshGen=0; boolean firstLoad=true, firstResume=true; Runnable pendingFilter;
    volatile boolean scanCancel=false;
    volatile int scanSeen=0, scanImported=0, scanErrors=0, scanSkipped=0;
    File exportSavFile=null; // separado de coverTarget: cancelar exportar .sav
    // ya no hace que el siguiente respaldo exporte el .sav por error
    AlertDialog scanDialog; TextView scanProgress;
    int lastConverted=0; long lastFreedBytes=0; // copias internas -> referencias
    // Un solo diálogo a la vez: tocar dos opciones seguidas (o que un
    // trabajo en fondo termine mientras abres otro menú) ya no apila
    // diálogos; el nuevo reemplaza al anterior.
    AlertDialog openDlg; long lastPlayAt=0, lastDrawerTapAt=0;
    boolean importing=false, updating=false;
    AlertDialog showDlg(AlertDialog.Builder b){
        if(isFinishing()||isDestroyed())return null;
        if(openDlg!=null&&openDlg.isShowing())openDlg.dismiss();
        AlertDialog d=b.create(); openDlg=d;
        d.setOnDismissListener(x->{ if(openDlg==d)openDlg=null; });
        d.show(); return d;
    }

    int dp(float v){ return Math.round(v*getResources().getDisplayMetrics().density); }
    File romsDir(){ File f=new File(getFilesDir(),"roms"); f.mkdirs(); return f; }
    static boolean isSnes(File f){ String n=f.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".sfc")||n.endsWith(".smc")||n.endsWith(".fig")||n.endsWith(".swc")||n.endsWith(".bs"); }
    static String base(File f){ String n=f.getName(); int i=n.lastIndexOf('.'); return i>0?n.substring(0,i):n; }
    static String system(File f){ return isSnes(f)?"SNES":"NES"; }

    // Contenedor con gesto de borde: deslizar desde la izquierda abre la barra
    // lateral y deslizarla a la izquierda la cierra (sin robar el scroll vertical).
    class Shell extends FrameLayout {
        float downX,downY; boolean dragging=false, fromEdge=false;
        Shell(Context c){ super(c); }
        @Override public boolean onInterceptTouchEvent(MotionEvent e){
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
                downX=e.getX(); downY=e.getY(); dragging=false;
                // Solo el borde izquierdo abre; ningun toque sobre la lista
                // (incluido el boton Play de la derecha) puede abrirla.
                fromEdge=(!drawerOpen&&downX<dp(18))||drawerOpen;
            } else if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&fromEdge){
                float dx=e.getX()-downX, dy=e.getY()-downY;
                if(Math.abs(dx)>dp(24)&&Math.abs(dx)>Math.abs(dy)*1.8f
                        &&((!drawerOpen&&dx>0)||(drawerOpen&&dx<0))){
                    dragging=true; return true; }
            }
            return super.onInterceptTouchEvent(e);
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(!dragging) return super.onTouchEvent(e);
            float dx=e.getX()-downX;
            if(e.getActionMasked()==MotionEvent.ACTION_MOVE){
                float base=drawerOpen?0:-drawerW;
                float tx=Math.max(-drawerW,Math.min(0,base+dx));
                drawer.setVisibility(View.VISIBLE); drawer.setTranslationX(tx);
                if(contentRoot!=null) contentRoot.setTranslationX(drawerW+tx);
                scrim.setVisibility(View.VISIBLE);
                scrim.setAlpha(0.22f*(1f+tx/(float)drawerW));
                return true;
            }
            if(e.getActionMasked()==MotionEvent.ACTION_UP
                    ||e.getActionMasked()==MotionEvent.ACTION_CANCEL){
                boolean open=drawerOpen?dx>-drawerW/3f:dx>drawerW/3f;
                dragging=false; setDrawer(open,true); return true;
            }
            return true;
        }
    }
    void setDrawer(boolean open,boolean animate){
        drawerOpen=open;
        if(open){ drawer.setVisibility(View.VISIBLE); scrim.setVisibility(View.VISIBLE); }
        drawer.setImportantForAccessibility(open
            ?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            :View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if(contentRoot!=null) contentRoot.setImportantForAccessibility(open
            ?View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            :View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        float tx=open?0:-drawerW, alpha=open?0.22f:0f;
        if(animate){
            drawer.animate().cancel(); scrim.animate().cancel();
            if(contentRoot!=null) contentRoot.animate().cancel();
            android.view.animation.Interpolator ease=
                new android.view.animation.DecelerateInterpolator();
            drawer.animate().translationX(tx).setDuration(220).setInterpolator(ease)
                .withEndAction(()->{
                if(!drawerOpen){ drawer.setVisibility(View.INVISIBLE);
                    scrim.setVisibility(View.GONE); } }).start();
            scrim.animate().alpha(alpha).setDuration(220).setInterpolator(ease).start();
            if(contentRoot!=null) contentRoot.animate()
                .translationX(open?drawerW:0).setDuration(220).setInterpolator(ease).start();
        } else {
            drawer.setTranslationX(tx); scrim.setAlpha(alpha);
            if(contentRoot!=null) contentRoot.setTranslationX(open?drawerW:0);
            drawer.setVisibility(open?View.VISIBLE:View.INVISIBLE);
            scrim.setVisibility(open?View.VISIBLE:View.GONE);
        }
    }
    @Override public void onBackPressed(){
        if(drawerOpen){ setDrawer(false,true); return; }
        super.onBackPressed();
    }
    int computeDrawerW(){
        return Math.min(dp(232),Math.round(getResources().getDisplayMetrics().widthPixels*0.82f)); }
    @Override public void onConfigurationChanged(android.content.res.Configuration cfg){
        super.onConfigurationChanged(cfg);
        // Rotar no recrea la pantalla: recalcular ancho y recolocar sin tapar portadas
        drawerW=computeDrawerW();
        if(drawer!=null){ ViewGroup.LayoutParams lp=drawer.getLayoutParams();
            lp.width=drawerW; drawer.setLayoutParams(lp);
            drawer.animate().cancel();
            drawer.setTranslationX(drawerOpen?0:-drawerW); }
        if(contentRoot!=null){ contentRoot.animate().cancel();
            contentRoot.setTranslationX(drawerOpen?drawerW:0); }
    }
    Button drawerItem(String t,Runnable action){
        Button b=new Button(this); b.setText(t); b.setAllCaps(false);
        b.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        b.setTextSize(15); b.setTextColor(Color.rgb(236,234,244));
        b.setMinHeight(dp(48)); b.setPadding(dp(12),0,dp(12),0);
        b.setContentDescription(t);
        GradientDrawable g=new GradientDrawable(); g.setColor(Color.TRANSPARENT);
        g.setCornerRadius(dp(12)); b.setBackground(g);
        b.setOnClickListener(v->{
            // Doble toque rápido en la barra ya no abre dos selectores/menús.
            long now=android.os.SystemClock.uptimeMillis();
            if(now-lastDrawerTapAt<500)return; lastDrawerTapAt=now;
            setDrawer(false,true); action.run(); });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(0,dp(1),0,dp(1)); b.setLayoutParams(lp); return b;
    }
    TextView label(String t,int size,int color,boolean bold){
        TextView v=new TextView(this); v.setText(t); v.setTextSize(size);
        v.setTextColor(color); if(bold)v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    @Override protected void onCreate(Bundle b){
        super.onCreate(b); prefs=getSharedPreferences("orange",MODE_PRIVATE);
        Extras.dialogHook=null;
        drawerW=computeDrawerW();
        shell=new Shell(this); shell.setBackgroundColor(Color.rgb(18,17,24));
        LinearLayout root=new LinearLayout(this); contentRoot=root;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(18,17,24));
        root.setPadding(dp(14),dp(10),dp(14),dp(8));
        shell.addView(root,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout top=new LinearLayout(this); top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Button menu=new Button(this); menu.setText("☰"); menu.setAllCaps(false);
        menu.setTextSize(18); menu.setTextColor(Color.WHITE);
        menu.setMinWidth(dp(48)); menu.setMinHeight(dp(48));
        menu.setPadding(0,0,0,0); menu.setContentDescription("Abrir barra lateral");
        menu.setBackground(roundBg(Color.rgb(35,32,46),Color.rgb(58,54,77)));
        menu.setOnClickListener(v->setDrawer(true,true));
        top.addView(menu,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout titles=new LinearLayout(this); titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(10),0,dp(8),0);
        titles.addView(label("Orange NES+SNES",19,Color.WHITE,true));
        titles.addView(label("Biblioteca · menú en ☰",11,Color.rgb(165,159,188),false));
        top.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(top);
        status=new TextView(this); status.setTextColor(Color.rgb(165,159,188));
        status.setTextSize(12); status.setPadding(dp(2),dp(6),dp(2),dp(6)); root.addView(status);
        list=new ListView(this); list.setDividerHeight(dp(8));
        list.setDivider(new ColorDrawable(Color.TRANSPARENT));
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setCacheColorHint(Color.TRANSPARENT);
        // Sin fast-scroll: su pulgar vive sobre el borde derecho, encima del
        // boton Play, y al tocarlo la lista saltaba a otros juegos.
        list.setFastScrollEnabled(false); list.setVerticalScrollBarEnabled(false);
        list.setScrollingCacheEnabled(false); list.setClipToPadding(false);
        list.setSmoothScrollbarEnabled(true); list.setScrollbarFadingEnabled(true);
        list.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        adapter=makeAdapter(); list.setAdapter(adapter);
        list.setOnItemClickListener((p,v,i,id)->{
            if(!drawerOpen&&i>=0&&i<shown.size()) play(shown.get(i)); });
        list.setOnItemLongClickListener((p,v,i,id)->{
            if(drawerOpen||i<0||i>=shown.size()) return true;
            gameMenu(shown.get(i)); return true; });
        root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        scrim=new View(this); scrim.setBackgroundColor(Color.BLACK); scrim.setAlpha(0f);
        scrim.setVisibility(View.GONE); scrim.setContentDescription("Cerrar barra lateral");
        scrim.setOnClickListener(v->setDrawer(false,true));
        shell.addView(scrim,new FrameLayout.LayoutParams(-1,-1));
        drawer=new LinearLayout(this); drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setBackgroundColor(Color.rgb(27,25,37)); drawer.setElevation(dp(16));
        drawer.setPadding(dp(16),dp(18),dp(16),dp(14));
        // Contenido desplazable: en horizontal caben búsqueda, filtros y todas las opciones
        ScrollView drawerScroll=new ScrollView(this);
        drawerScroll.setVerticalScrollBarEnabled(false); drawerScroll.setFillViewport(true);
        LinearLayout drawerInner=new LinearLayout(this);
        drawerInner.setOrientation(LinearLayout.VERTICAL);
        drawerScroll.addView(drawerInner,new ScrollView.LayoutParams(-1,-2));
        drawer.addView(drawerScroll,new LinearLayout.LayoutParams(-1,0,1));
        drawerInner.addView(label("🍊 Orange",20,Color.WHITE,true));
        drawerInner.addView(label("NES+SNES · biblioteca personal",12,Color.rgb(165,159,188),false));
        View div=new View(this); div.setBackgroundColor(Color.rgb(58,54,77));
        LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(-1,dp(1));
        dlp.setMargins(0,dp(14),0,dp(10)); drawerInner.addView(div,dlp);
        search=new EditText(this); search.setHint("Buscar juego…");
        search.setTextColor(Color.WHITE); search.setHintTextColor(Color.rgb(140,134,165));
        search.setTextSize(15); search.setMinHeight(dp(48)); search.setSingleLine(true);
        search.setPadding(dp(14),0,dp(14),0);
        search.setBackground(roundBg(Color.rgb(35,32,46),Color.rgb(58,54,77)));
        search.setContentDescription("Buscar juego");
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setOnEditorActionListener((v,a,e)->{ setDrawer(false,true); return true; });
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){
                if(pendingFilter!=null) ui.removeCallbacks(pendingFilter);
                pendingFilter=()->applyFilter(); ui.postDelayed(pendingFilter,120); }
            public void afterTextChanged(Editable s){} });
        LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(-1,dp(48));
        slp.setMargins(0,dp(2),0,dp(8)); drawerInner.addView(search,slp);
        String[][] chipRows={{"Todos","NES"},{"SNES","★ Favoritos"}};
        for(String[] rowNames:chipRows){
            LinearLayout chipRow=new LinearLayout(this);
            chipRow.setOrientation(LinearLayout.HORIZONTAL);
            for(String f:rowNames){
                Button c=btn(f,v->{filter=f; applyFilter(); setDrawer(false,true);});
                chipBtns.add(c);
                LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(0,dp(48),1);
                clp.setMargins(dp(3),dp(2),dp(3),dp(2)); c.setLayoutParams(clp);
                chipRow.addView(c);
            }
            drawerInner.addView(chipRow);
        }
        View div2=new View(this); div2.setBackgroundColor(Color.rgb(58,54,77));
        LinearLayout.LayoutParams d2lp=new LinearLayout.LayoutParams(-1,dp(1));
        d2lp.setMargins(0,dp(10),0,dp(8)); drawerInner.addView(div2,d2lp);
        drawerInner.addView(drawerItem("▦  Biblioteca",()->{
            // Ya estás aquí: vuelve a Todos, limpia búsqueda y sube al inicio
            // (antes era un botón muerto que solo cerraba la barra).
            filter="Todos"; highlightName=null;
            if(search!=null&&search.getText().length()>0)search.setText("");
            applyFilter();
            if(list!=null)list.post(()->list.setSelection(0));
        }));
        drawerInner.addView(drawerItem("＋  Importar ROMs",()->pick(REQ_IMPORT,true)));
        drawerInner.addView(drawerItem("🔎  Escanear carpeta / SD",()->
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),REQ_SCAN)));
        drawerInner.addView(drawerItem("🧹  Liberar espacio · ZIP sin duplicar",this::showFreeSpace));
        drawerInner.addView(drawerItem("☁  Sync y respaldo",this::syncDialog));
        drawerInner.addView(drawerItem("📊  Estadísticas",()->Extras.showStats(this,games)));
        drawerInner.addView(drawerItem("🏅  Logros",()->Extras.showAchievements(this)));
        drawerInner.addView(drawerItem("🎯  Periféricos y packs",this::peripheralsInfo));
        drawerInner.addView(drawerItem("🏆  RetroAchievements",()->Extras.raConfig(this)));
        drawerInner.addView(drawerItem("⚙  Ajustes y créditos",this::settings));
        drawerInner.addView(drawerItem("🔄  Buscar actualización",this::checkUpdate));
        View spacer=new View(this);
        drawerInner.addView(spacer,new LinearLayout.LayoutParams(-1,dp(18)));
        drawerInner.addView(label("zakponeck\nvargvikernes05@gmail.com\n"
            +"FCEUmm GPL-2.0 · bsnes-mercury GPL-3.0\nSin juegos ni BIOS incluidos",
            11,Color.rgb(140,134,165),false));
        FrameLayout.LayoutParams drlp=new FrameLayout.LayoutParams(drawerW,-1,Gravity.START);
        shell.addView(drawer,drlp);
        drawer.setTranslationX(-drawerW); drawer.setVisibility(View.INVISIBLE);
        shell.setOnApplyWindowInsetsListener((v,in)->{
            int l=in.getSystemWindowInsetLeft(), t=in.getSystemWindowInsetTop(),
                r=in.getSystemWindowInsetRight(), bt=in.getSystemWindowInsetBottom();
            if(Build.VERSION.SDK_INT>=28&&in.getDisplayCutout()!=null){
                android.view.DisplayCutout cut=in.getDisplayCutout();
                l=Math.max(l,cut.getSafeInsetLeft()); t=Math.max(t,cut.getSafeInsetTop());
                r=Math.max(r,cut.getSafeInsetRight()); bt=Math.max(bt,cut.getSafeInsetBottom()); }
            root.setPadding(dp(14)+l,dp(10)+t,dp(14)+r,dp(8)+bt);
            drawer.setPadding(dp(16)+l,dp(18)+t,dp(16),dp(14)+bt);
            return in; });
        setContentView(shell); refresh();
        String playPath=getIntent()==null?null:getIntent().getStringExtra("play");
        if(playPath!=null){ File pf=new File(playPath); if(pf.isFile())play(pf); }
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent); setIntent(intent);
        String playPath=intent==null?null:intent.getStringExtra("play");
        if(playPath!=null){ File pf=new File(playPath);
            if(pf.isFile())play(pf); else toast("Ese juego ya no está en la biblioteca"); }
    }
    GradientDrawable roundBg(int fill,int stroke){
        GradientDrawable g=new GradientDrawable(); g.setColor(fill);
        g.setCornerRadius(dp(14)); g.setStroke(dp(1),stroke); return g; }
    void styleBtn(Button b,boolean selected){
        b.setBackground(roundBg(selected?Color.rgb(236,234,244):Color.rgb(35,32,46),
            selected?Color.rgb(236,234,244):Color.rgb(58,54,77)));
        b.setTextColor(selected?Color.rgb(24,22,34):Color.rgb(205,200,222)); }
    Button btn(String t,View.OnClickListener l){
        Button b=new Button(this); b.setText(t); b.setAllCaps(false);
        b.setMinHeight(dp(48)); b.setMinimumWidth(dp(48));
        b.setMaxLines(1); b.setEllipsize(null); b.setPadding(dp(14),0,dp(14),0);
        b.setContentDescription(t); b.setTextSize(14); styleBtn(b,false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(48));
        lp.setMargins(dp(3),dp(2),dp(3),dp(2));
        b.setLayoutParams(lp); return b;
    }
    void pick(int req,boolean multiple){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*"); i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multiple);
        // Permiso permanente: la biblioteca guarda referencias al original.
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
            |Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i,req);
    }
    void refresh(){ refresh(null); }
    void refresh(Runnable after){ // disco en hilo fondo: arranque y vuelta sin tirones
        final int gen=++refreshGen;
        if(firstLoad&&status!=null) status.setText("Cargando biblioteca…");
        new Thread(()->{
            List<File> found=new ArrayList<>(); collectInto(romsDir(),found);
            Collections.sort(found,(a,b)->a.getName().compareToIgnoreCase(b.getName()));
            Map<String,String> meta=new HashMap<>(), lower=new HashMap<>();
            Map<String,Long> stamps=new HashMap<>(); Set<String> favs=new HashSet<>();
            for(File f:found){
                long mins=prefs.getLong("time_"+f.getName(),0)/60000;
                int states=0; File sd=new File(getFilesDir(),"states/"+base(f));
                String[] names=sd.isDirectory()?sd.list():null;
                if(names!=null) for(String x:names) if(x.endsWith(".state")) states++;
                meta.put(f.getAbsolutePath(),system(f)+" · "+(RomRef.displaySize(f)/1024)+" KB · estados "
                    +states+"/10 · "+mins+" min"+(RomRef.isRef(f)?" · 🔗 sin duplicar":"")
                    +(hasMsu(f)?" · 💿 MSU-1":"")+(hasHdPack(f)?" · 🖼 HD":""));
                File c=new File(getFilesDir(),"covers/"+base(f)+".png");
                stamps.put(f.getAbsolutePath(),c.isFile()?c.lastModified():0L);
                lower.put(f.getAbsolutePath(),f.getName().toLowerCase(Locale.ROOT));
                if(prefs.getBoolean("fav_"+f.getName(),false)) favs.add(f.getName());
            }
            runOnUiThread(()->{
                if(gen!=refreshGen||isFinishing()) return;
                firstLoad=false;
                games.clear(); games.addAll(found);
                metaCache.clear(); metaCache.putAll(meta);
                coverStamp.clear(); coverStamp.putAll(stamps);
                nameLower.clear(); nameLower.putAll(lower);
                favNames.clear(); favNames.addAll(favs);
                applyFilter(); if(after!=null) after.run();
            });
        },"orange-library").start();
    }
    void applyFilter(){ // buscar/filtrar NO toca disco: fluido con bibliotecas grandes
        if(list==null||status==null)return;
        if(pendingFilter!=null){ ui.removeCallbacks(pendingFilter); pendingFilter=null; }
        String q=search==null?"":search.getText().toString().toLowerCase(Locale.ROOT).trim();
        shown.clear();
        for(File f:games){
            if(filter.equals("NES")&&isSnes(f)) continue;
            if(filter.equals("SNES")&&!isSnes(f)) continue;
            if(filter.equals("★ Favoritos")&&!favNames.contains(f.getName())) continue;
            if(!q.isEmpty()){ String ln=nameLower.get(f.getAbsolutePath());
                if(ln==null||!ln.contains(q)) continue; }
            shown.add(f);
        }
        String[] names={"Todos","NES","SNES","★ Favoritos"};
        for(int i=0;i<chipBtns.size()&&i<names.length;i++) styleBtn(chipBtns.get(i),filter.equals(names[i]));
        status.setText(games.isEmpty()
            ? "Sin juegos todavía · abre ☰ → Importar ROMs (NES/SNES, también en ZIP)"
            : shown.isEmpty() ? "Ningún juego coincide con «"+filter+"» / la búsqueda"
            : shown.size()+" juego"+(shown.size()==1?"":"s")+" · "+filter+" · toca para jugar, mantén para opciones");
        if(adapter!=null)adapter.notifyDataSetChanged();
    }
    static class Holder{ImageView img;TextView name,meta;Button play;LinearLayout row;GradientDrawable bg;}
    BaseAdapter makeAdapter(){
        return new BaseAdapter(){
            public int getCount(){return shown.size();}
            public Object getItem(int i){return shown.get(i);}
            public long getItemId(int i){return shown.get(i).getAbsolutePath().hashCode();}
            public View getView(int i,View v,ViewGroup p){
                File f=shown.get(i); Holder h;
                if(v==null){ // crear una vez y reciclar al hacer scroll
                    h=new Holder();
                    h.row=new LinearLayout(MainActivity.this);
                    h.row.setOrientation(LinearLayout.HORIZONTAL);
                    h.row.setPadding(dp(10),dp(9),dp(10),dp(9)); h.row.setMinimumHeight(dp(72));
                    h.row.setGravity(Gravity.CENTER_VERTICAL);
                    h.img=new ImageView(MainActivity.this);
                    h.img.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    h.row.addView(h.img,new LinearLayout.LayoutParams(dp(48),dp(60)));
                    LinearLayout col=new LinearLayout(MainActivity.this);
                    col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(12),dp(2),dp(8),dp(2));
                    h.name=new TextView(MainActivity.this);
                    h.name.setTextColor(Color.WHITE); h.name.setTextSize(16); h.name.setMaxLines(2);
                    h.name.setEllipsize(TextUtils.TruncateAt.END); col.addView(h.name);
                    h.meta=new TextView(MainActivity.this);
                    h.meta.setTextColor(Color.rgb(165,159,188)); h.meta.setTextSize(12); col.addView(h.meta);
                    h.play=new Button(MainActivity.this); h.play.setText("▶"); h.play.setAllCaps(false);
                    h.play.setTextSize(15); h.play.setMinWidth(dp(48)); h.play.setMinHeight(dp(48));
                    h.play.setPadding(0,0,0,0); h.play.setMaxLines(1); styleBtn(h.play,true);
                    h.row.addView(col,new LinearLayout.LayoutParams(0,-2,1));
                    h.row.addView(h.play,new LinearLayout.LayoutParams(dp(48),dp(48)));
                    h.row.setTag(h); v=h.row;
                } else h=(Holder)v.getTag();
                boolean fresh=f.getName().equals(highlightName);
                if(h.bg==null){ h.bg=new GradientDrawable(); h.bg.setCornerRadius(dp(14));
                    h.row.setBackground(h.bg); }
                h.bg.setColor(fresh?Color.rgb(52,48,80):Color.rgb(30,28,41));
                h.bg.setStroke(dp(1),fresh?Color.rgb(158,148,214):Color.rgb(58,54,77));
                h.row.setContentDescription(base(f)+", "+system(f));
                h.img.setTag(f.getAbsolutePath()); bindCover(h.img,f);
                h.img.setContentDescription("Carátula de "+base(f));
                h.name.setText((favNames.contains(f.getName())?"★ ":"")+base(f));
                String meta=metaCache.get(f.getAbsolutePath());
                h.meta.setText((meta==null?system(f):meta)+(fresh?" · recién importada ✓":""));
                h.play.setContentDescription("Jugar "+base(f));
                // Juego exacto capturado al bajar el dedo: aunque la fila se
                // recicle o la lista se mueva, Play abre el elegido y el
                // toque no se convierte en scroll ni en gesto de barra.
                final File chosen=f;
                h.play.setOnTouchListener((x,ev)->{
                    if(ev.getActionMasked()==MotionEvent.ACTION_DOWN){
                        x.getParent().requestDisallowInterceptTouchEvent(true);
                        x.setPressed(true); return true;
                    }
                    if(ev.getActionMasked()==MotionEvent.ACTION_UP){
                        x.setPressed(false);
                        boolean inside=ev.getX()>=-dp(12)&&ev.getX()<=x.getWidth()+dp(12)
                            &&ev.getY()>=-dp(12)&&ev.getY()<=x.getHeight()+dp(12);
                        if(inside&&!drawerOpen) play(chosen);
                        return true;
                    }
                    if(ev.getActionMasked()==MotionEvent.ACTION_CANCEL){
                        x.setPressed(false); return true;
                    }
                    return true;
                });
                h.play.setOnClickListener(x->{ if(!drawerOpen) play(chosen); });
                return v;
            }
        };
    }
    void collectInto(File d,List<File> out){ collectInto(d,out,0); }
    void collectInto(File d,List<File> out,int depth){
        if(depth>6)return;
        File[] fs=d.listFiles(); if(fs==null)return;
        for(File f:fs){ if(f.getName().contains(".tmp-"))continue;
            if(f.isDirectory()) collectInto(f,out,depth+1);
            else { String n=f.getName().toLowerCase(Locale.ROOT);
                for(String e:EXT) if(n.endsWith(e)){ out.add(f); break; } } }
    }
    Bitmap placeholder(File f){
        String key="gen|"+f.getAbsolutePath();
        Bitmap cached=coverCache.get(key); if(cached!=null) return cached;
        Bitmap b=Bitmap.createBitmap(168,216,Bitmap.Config.ARGB_8888);
        Canvas cv=new Canvas(b);
        cv.drawColor(isSnes(f)?Color.rgb(64,58,112):Color.rgb(104,58,72));
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); p.setColor(Color.WHITE);
        p.setTextSize(36); p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextAlign(Paint.Align.CENTER);
        cv.drawText(system(f),84,62,p); p.setTextSize(24);
        String t=base(f); if(t.length()>14)t=t.substring(0,14)+"…";
        cv.drawText(t,84,125,p); p.setTextSize(34); cv.drawText("▶",84,182,p);
        coverCache.put(key,b); return b;
    }
    Bitmap decodeCover(File f){
        File c=new File(getFilesDir(),"covers/"+base(f)+".png");
        if(!c.isFile()) return null;
        BitmapFactory.Options o=new BitmapFactory.Options(); o.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(c.getAbsolutePath(),o);
        if(o.outWidth<=0||o.outHeight<=0)return null;
        int sample=1; while(o.outWidth/sample>224||o.outHeight/sample>288)sample*=2;
        o.inJustDecodeBounds=false; o.inSampleSize=sample;
        return BitmapFactory.decodeFile(c.getAbsolutePath(),o);
    }
    void bindCover(ImageView img,File f){ // scroll sin decodificar en el hilo principal
        String path=f.getAbsolutePath();
        Long stamp=coverStamp.get(path);
        String key=path+"|"+(stamp==null?0L:stamp);
        Bitmap cached=coverCache.get(key);
        if(cached!=null){ img.setImageBitmap(cached); return; }
        img.setImageBitmap(placeholder(f));
        if(stamp==null||stamp==0L){ coverCache.put(key,placeholder(f)); return; }
        if(!coverLoading.add(key)) return;
        coverExec.execute(()->{
            Bitmap b=decodeCover(f);
            if(b!=null) coverCache.put(key,b);
            coverLoading.remove(key);
            if(b!=null) runOnUiThread(()->{
                if(path.equals(img.getTag())) img.setImageBitmap(b); });
        });
    }
    Bitmap cover(File f){ // sincrono solo para acceso directo (accion del usuario)
        Long stamp=coverStamp.get(f.getAbsolutePath());
        String key=f.getAbsolutePath()+"|"+(stamp==null?0L:stamp);
        Bitmap cached=coverCache.get(key); if(cached!=null) return cached;
        Bitmap b=decodeCover(f);
        if(b==null) b=placeholder(f);
        coverCache.put(key,b); return b;
    }
    void play(File f){
        // Doble toque en la fila/▶ ya no abre dos veces el emulador.
        long now=android.os.SystemClock.uptimeMillis();
        if(now-lastPlayAt<900)return; lastPlayAt=now;
        if(!f.isFile()){ toast("Ese juego ya no está en la biblioteca"); refresh(); return; }
        Intent i=new Intent(this,EmulatorActivity.class);
        i.putExtra("rom",f.getAbsolutePath()); i.putExtra("snes",isSnes(f));
        startActivity(i);
    }
    void gameMenu(File f){
        boolean fav=prefs.getBoolean("fav_"+f.getName(),false);
        showDlg(new AlertDialog.Builder(this).setTitle(base(f))
            .setItems(new String[]{"▶ Jugar",fav?"Quitar favorito":"★ Favorito","🖼 Poner carátula",
                "🌐 Carátula online (solo si la pides)","🩹 Aplicar parche IPS/UPS/BPS",
                isSnes(f)?"💿 Importar MSU-1 (.msu/.pcm)":"🖼 Importar HD pack ZIP",
                "📝 Notas y guía offline","📌 Acceso directo en inicio",
                "Exportar .sav","Borrar juego (conserva estados)","Créditos y licencias"},(d,w)->{
                if(w==0)play(f);
                else if(w==1){prefs.edit().putBoolean("fav_"+f.getName(),!fav).apply();
                    if(fav)favNames.remove(f.getName()); else favNames.add(f.getName());
                    if(!fav)Extras.unlock(this,"fav");applyFilter();}
                else if(w==2){coverTarget=f;pick(REQ_COVER,false);}
                else if(w==3)Extras.onlineCover(this,f,this::refresh);
                else if(w==4){coverTarget=f;pick(REQ_PATCH,false);}
                else if(w==5){coverTarget=f;pick(isSnes(f)?REQ_MSU:REQ_HDPACK,isSnes(f));}
                else if(w==6)Extras.notes(this,f);
                else if(w==7)Extras.shortcut(this,f,cover(f));
                else if(w==8)exportSav(f);
                else if(w==9)confirmDelete(f);
                else credits();
            }));
    }
    void peripheralsInfo(){
        showDlg(new AlertDialog.Builder(this).setTitle("🎯 Periféricos y packs")
            .setMessage("En el juego: ☰ → Periférico.\n\n"
            +"👥 Multitap (SNES) / Four Score (NES): hasta 4 jugadores con mandos "
            +"Bluetooth/USB; cada mando nuevo se asigna P1, P2, P3, P4.\n\n"
            +"🎯 Zapper (NES) y Super Scope (SNES): toca la imagen para apuntar y "
            +"disparar; en Super Scope un segundo dedo es el botón cursor.\n\n"
            +"💿 MSU-1 (SNES): importa el .msu y sus .pcm (mantén pulsado el juego "
            +"o impórtalos junto a la ROM/ZIP); deben compartir nombre base.\n\n"
            +"🖼 HD packs (NES): mantén pulsado el juego → Importar HD pack ZIP "
            +"(debe contener hires.txt). Se aplica al abrir el juego.\n\n"
            +"🎨 Skins y shaders: en el juego, ☰ → Skin / Shader.")
            .setPositiveButton("OK",null));
    }
    boolean hasMsu(File f){
        return isSnes(f)&&new File(f.getParentFile(),base(f)+".msu").isFile();
    }
    boolean hasHdPack(File f){
        return !isSnes(f)&&new File(getFilesDir(),"system/HdPacks/"+base(f)+"/hires.txt").isFile();
    }
    int presentationMode(){
        return Presentation.clamp(prefs.getInt(
            Presentation.PREF_KEY,Presentation.DEFAULT));
    }
    void pickPresentation(){
        showDlg(new AlertDialog.Builder(this).setTitle("🖥 Resolución de presentación")
            .setSingleChoiceItems(Presentation.LABELS,presentationMode(),(d,w)->{
                prefs.edit().putInt(Presentation.PREF_KEY,w).apply();
                d.dismiss();
                toast("Resolución: "+Presentation.NAMES[w]+" · "+Presentation.NOTE);
            }));
    }
    void settings(){
        showDlg(new AlertDialog.Builder(this).setTitle("⚙ Ajustes")
            .setMessage("Orange NES+SNES v"+appVersion()+"\nCréditos: zakponeck\nvargvikernes05@gmail.com\n\n"+
            "NES: FCEUmm (libretro), GPL-2.0.\nSNES: bsnes-mercury (libretro), GPL-3.0.\n"+
            "Puente libretro propio. Licencias completas dentro del APK (assets).\n\n"+
            "APK universal: arm64-v8a, armeabi-v7a, x86_64 y x86. Android 7+.\n"+
            "ZIP y ROMs se leen desde tu archivo original sin duplicarlos en datos (☰ → Liberar espacio).\n"+
            "Controles: en el juego, ☰ → Estilo de controles (redondos, cuadrados, pastilla, cristal, sólido retro y palanca analógica) y Editar controles (mover, tamaño y 👁 ocultar/mostrar cada botón uno por uno; el ☰ siempre queda visible).\n"+
            "Periféricos: ☰ → Periférico (multitap/Four Score 4P, Zapper, Super Scope). "+
            "MSU-1 y HD packs desde el menú del juego en la biblioteca.\n"+
            "🖥 Resolución de presentación: "+Presentation.NAMES[presentationMode()]
            +" (botón de abajo o en el juego, ☰ → Resolución; se guarda y se aplica al momento). "
            +Presentation.NOTE+"\n\n"+
            "No incluye juegos, ROMs ni BIOS. Usa solo copias de tus propios cartuchos.\n\n"+
            "✨ Novedades v1.6.2 (pulido): esta pantalla ahora dice qué probar y "+
            "los límites honestos sin salir de Ajustes, y «Buscar actualización» "+
            "también vive aquí (antes solo en la barra lateral ☰). Núcleos, "+
            "controles, saves y estados no cambian: instala encima con la misma firma.\n"+
            "🧪 Qué probar en tu teléfono: abrir un NES y un SNES, ☰ → Reiniciar "+
            "juego (con confirmación), Editar controles (ocultar/mostrar un botón), "+
            "Resolución Original/720p suave y Liberar espacio.\n"+
            "⚠️ Límites honestos: 480p/720p/1080p suave es presentación bilineal, "+
            "no render nativo; RetroAchievements es perfil/puntos, sin desbloqueo "+
            "en servidor; el WiFi pide mismo juego y misma red/VPN.")
            .setNeutralButton("🖥 Resolución: "+Presentation.NAMES[presentationMode()],
                (d,w)->pickPresentation())
            .setNegativeButton("🔄 Buscar actualización",(d,w)->checkUpdate())
            .setPositiveButton("OK",null));
    }
    String appVersion(){
        try{ return getPackageManager().getPackageInfo(getPackageName(),0).versionName; }
        catch(Exception e){ return "1.6.2"; }
    }
    /** Actualización manual (solo si la pides): consulta el último Release
     *  de GitHub y, si hay versión nueva, ofrece descargar el APK firmado
     *  con la misma firma (instala encima conservando tus datos). */
    void checkUpdate(){
        if(updating){ toast("Ya estoy buscando actualización…"); return; }
        updating=true;
        toast("Buscando actualización…");
        new Thread(()->{
            try{
                HttpURLConnection c=(HttpURLConnection)new URL(
                    "https://api.github.com/repos/zakponeck/orange-nes-snes/releases/latest")
                    .openConnection();
                c.setConnectTimeout(10000); c.setReadTimeout(15000);
                c.setRequestProperty("Accept","application/vnd.github+json");
                c.setRequestProperty("User-Agent","Orange-NES-SNES");
                if(c.getResponseCode()!=200)
                    throw new IOException("GitHub respondió "+c.getResponseCode());
                String body;
                try(InputStream in=c.getInputStream()){
                    ByteArrayOutputStream bos=new ByteArrayOutputStream();
                    copyLimitedStream(in,bos,1024*1024); body=bos.toString("UTF-8"); }
                String tag=jsonField(body,"tag_name");
                String page=jsonField(body,"html_url");
                String apk=null; int from=0;
                while(true){ int i=body.indexOf("\"browser_download_url\"",from);
                    if(i<0)break;
                    String u=jsonField(body.substring(i),"browser_download_url");
                    if(u!=null&&u.toLowerCase(Locale.ROOT).endsWith(".apk")){apk=u;break;}
                    from=i+10; }
                final String latest=tag==null?"":tag.replaceFirst("^v","");
                final String url=apk!=null?apk:page;
                final String current=appVersion();
                runOnUiThread(()->{ updating=false;
                    if(isFinishing()||isDestroyed())return; // diálogo tardío = cierre
                    if(latest.isEmpty()||url==null){
                        toast("No se pudo leer la última versión"); return; }
                    if(compareVersions(latest,current)>0){
                        showDlg(new AlertDialog.Builder(this)
                            .setTitle("🔄 Actualización v"+latest)
                            .setMessage("Tienes la v"+current+". La v"+latest
                                +" se instala encima con la misma firma y conserva "
                                +"biblioteca, saves, estados y controles.")
                            .setPositiveButton("Descargar APK",(d,w)->{
                                try{ startActivity(new Intent(Intent.ACTION_VIEW,
                                    Uri.parse(url))); }
                                catch(Exception e){ toast("No se pudo abrir la descarga"); } })
                            .setNegativeButton("Ahora no",null));
                    } else toast("Ya tienes la última versión (v"+current+") ✓");
                });
            }catch(Exception e){ runOnUiThread(()->{ updating=false;
                if(!isFinishing()&&!isDestroyed())
                    toast("Actualización: "+e.getMessage()); }); }
        }).start();
    }
    static String jsonField(String json,String name){
        int i=json.indexOf("\""+name+"\""); if(i<0)return null;
        int c=json.indexOf(':',i); if(c<0)return null;
        int a=json.indexOf('"',c); if(a<0)return null;
        int b=json.indexOf('"',a+1); if(b<0)return null;
        return json.substring(a+1,b);
    }
    static int compareVersions(String a,String b){
        String[] pa=a.split("\\."), pb=b.split("\\.");
        for(int i=0;i<Math.max(pa.length,pb.length);i++){
            int x=i<pa.length?parseNum(pa[i]):0, y=i<pb.length?parseNum(pb[i]):0;
            if(x!=y)return Integer.compare(x,y); }
        return 0;
    }
    static int parseNum(String s){
        int n=0; for(int i=0;i<s.length()&&Character.isDigit(s.charAt(i));i++)
            n=n*10+(s.charAt(i)-'0'); return n;
    }
    void credits(){
        showDlg(new AlertDialog.Builder(this).setTitle("Créditos")
            .setMessage("Orange NES+SNES de zakponeck\nvargvikernes05@gmail.com\n\nNES: FCEUmm (libretro), GPL-2.0.\n"+
            "SNES: bsnes-mercury (libretro), GPL-3.0.\nPuente libretro propio.\n\n"+
            "No incluye juegos, ROMs ni BIOS. Usa solo copias de tus propios cartuchos.")
            .setPositiveButton("OK",null));
    }
    void confirmDelete(File f){
        showDlg(new AlertDialog.Builder(this).setTitle("Borrar "+base(f)+"?")
            .setMessage(RomRef.isRef(f)
                ?"Se quita de la biblioteca. Tu ZIP/ROM original no se borra; estados y .sav se conservan."
                :"Se borra la copia interna antigua. Estados y .sav se conservan.")
            .setPositiveButton("Borrar",(d,w)->{
                if(f.delete()){ if(f.getName().equals(highlightName))highlightName=null;
                    toast("Juego borrado"); }
                else toast("No se pudo borrar "+base(f));
                refresh(); })
            .setNegativeButton("Cancelar",null));
    }
    void exportSav(File f){
        File sav=new File(getFilesDir(),"saves/"+base(f)+".sav");
        if(!sav.isFile()){toast("Este juego aún no tiene .sav");return;}
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/octet-stream"); i.putExtra(Intent.EXTRA_TITLE,sav.getName());
        exportSavFile=sav; startActivityForResult(i,REQ_EXPORT);
    }
    void syncDialog(){
        showDlg(new AlertDialog.Builder(this).setTitle("Sync y respaldo")
            .setItems(new String[]{"Exportar respaldo ZIP (saves+estados+carátulas)",
                "Importar respaldo ZIP","WebDAV: subir respaldo","WebDAV: bajar respaldo",
                "Configurar WebDAV","Sync: guardar versión local","Sync: restaurar versión local"},(d,w)->{
                if(w==0){ exportSavFile=null;
                    Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("application/zip");
                    i.putExtra(Intent.EXTRA_TITLE,"orange-nes-snes-backup.zip");
                    startActivityForResult(i,REQ_EXPORT); }
                else if(w==1)pick(REQ_IMPORT_ZIP,false);
                else if(w==2)webdav(true);
                else if(w==3)webdav(false);
                else if(w==4)webdavConfig();
                else if(w==5)localVersion(true);
                else localVersion(false);
            }));
    }
    void localVersion(boolean save){
        File dir=new File(getFilesDir(),"backups"); dir.mkdirs();
        if(save){
            File tmp=new File(dir,"backup.tmp-"+System.nanoTime()+".zip");
            File f=new File(dir,"backup-"+System.currentTimeMillis()+".zip");
            try{
                int count;
                try(OutputStream o=new FileOutputStream(tmp)){ count=writeBackup(o); }
                if(count==0){ tmp.delete();
                    toast("Aún no hay saves/estados/carátulas que respaldar"); return; }
                if(!tmp.renameTo(f))throw new IOException("no se pudo guardar la versión");
                // conservar últimas 5 versiones (solo backups, nunca temporales)
                File[] all=dir.listFiles((d,n)->n.startsWith("backup-")&&n.endsWith(".zip"));
                if(all!=null){ Arrays.sort(all,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
                    for(int i=5;i<all.length;i++)all[i].delete(); }
                toast("Versión local guardada ✓ ("+count+" archivos, últimas 5)");
            }catch(Exception e){ tmp.delete(); toast("Sync falló: "+e.getMessage()); }
        } else {
            File[] fs=dir.listFiles((d,n)->n.startsWith("backup-")&&n.endsWith(".zip"));
            if(fs==null||fs.length==0){toast("Sin versiones locales");return;}
            Arrays.sort(fs,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
            String[] names=new String[fs.length];
            for(int i=0;i<fs.length;i++)names[i]=new Date(fs[i].lastModified())+" · "+(fs[i].length()/1024)+" KB";
            final File[] versions=fs;
            showDlg(new AlertDialog.Builder(this).setTitle("Restaurar versión local")
                .setItems(names,(d,w)->new Thread(()->{
                    try(InputStream in=new FileInputStream(versions[w])){
                        int n=readBackup(in);
                        runOnUiThread(()->{toast("Restaurado ✓ ("+n+" archivos)");refresh();});
                    }catch(Exception e){ runOnUiThread(()->
                        toast("Error: "+e.getMessage())); }
                }).start()));
        }
    }
    EditText field(String hint){
        EditText e=new EditText(this); e.setMinHeight(dp(52));
        e.setPadding(dp(14),dp(12),dp(14),dp(12));
        e.setTextColor(Color.WHITE); e.setHintTextColor(Color.rgb(140,134,165));
        e.setTextSize(15); e.setHint(hint); e.setSingleLine(true);
        e.setBackground(roundBg(Color.rgb(35,32,46),Color.rgb(58,54,77)));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(0,dp(4),0,dp(4)); e.setLayoutParams(lp); return e;
    }
    void webdavConfig(){
        LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20),dp(8),dp(20),dp(4));
        EditText url=field("https://servidor/remote.php/dav/files/usuario/orange.zip");
        url.setText(prefs.getString("dav_url","")); col.addView(url);
        EditText user=field("Usuario");
        user.setText(prefs.getString("dav_user","")); col.addView(user);
        EditText pass=field("Contraseña (solo en tu teléfono)");
        pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pass.setText(prefs.getString("dav_pass","")); // guardar sin reescribirla no la borra
        col.addView(pass);
        showDlg(new AlertDialog.Builder(this).setTitle("WebDAV").setView(col)
            .setPositiveButton("Guardar",(d,w)->prefs.edit()
                .putString("dav_url",url.getText().toString().trim())
                .putString("dav_user",user.getText().toString().trim())
                .putString("dav_pass",pass.getText().toString()).apply())
            .setNegativeButton("Cancelar",null));
    }
    void webdav(boolean upload){
        String url=prefs.getString("dav_url",""), user=prefs.getString("dav_user",""),
               pass=prefs.getString("dav_pass","");
        if(url.isEmpty()){toast("Configura WebDAV primero");webdavConfig();return;}
        toast(upload?"Subiendo respaldo…":"Bajando respaldo…");
        new Thread(()->{
            try{
                HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
                c.setConnectTimeout(15000); c.setReadTimeout(60000);
                if(!user.isEmpty()){
                    String auth=Base64.encodeToString((user+":"+pass).getBytes(StandardCharsets.UTF_8),Base64.NO_WRAP);
                    c.setRequestProperty("Authorization","Basic "+auth);
                }
                if(upload){
                    c.setRequestMethod("PUT"); c.setDoOutput(true);
                    ByteArrayOutputStream bos=new ByteArrayOutputStream(); writeBackup(bos);
                    try(OutputStream o=c.getOutputStream()){o.write(bos.toByteArray());}
                } else c.setRequestMethod("GET");
                int code=c.getResponseCode();
                if(code>=200&&code<300){
                    int n=upload?0:readBackup(c.getInputStream());
                    runOnUiThread(()->{toast(upload?"Respaldo subido ✓"
                        :"Respaldo bajado ✓ ("+n+" archivos)");refresh();});
                } else runOnUiThread(()->toast("WebDAV respondió "+code));
                c.disconnect();
            }catch(Exception e){ runOnUiThread(()->toast("Sync falló: "+e.getMessage())); }
        }).start();
    }
    int writeBackup(OutputStream out) throws IOException {
        int[] count={0};
        try(ZipOutputStream z=new ZipOutputStream(out)){
            for(String dir:new String[]{"saves","states","covers","notes"})
                zipDir(z,new File(getFilesDir(),dir),dir,count);
        }
        return count[0];
    }
    void zipDir(ZipOutputStream z,File f,String path,int[] count) throws IOException {
        if(!f.exists()||f.getName().contains(".tmp-"))return;
        if(f.isDirectory()){ File[] fs=f.listFiles(); if(fs!=null)
            for(File c:fs) zipDir(z,c,path+"/"+c.getName(),count); return; }
        z.putNextEntry(new ZipEntry(path));
        try(InputStream in=new FileInputStream(f)){ copy(in,z); }
        z.closeEntry(); count[0]++;
    }
    /** Restaura en dos fases: primero extrae y valida TODO en una carpeta
     *  temporal; solo si el ZIP es un respaldo válido toca los datos reales.
     *  Un ZIP corrupto/ajeno ya no borra ni deja a medias saves y estados. */
    int readBackup(InputStream in) throws IOException {
        File stage=new File(getCacheDir(),"backup-stage-"+System.nanoTime());
        stage.mkdirs();
        List<File[]> staged=new ArrayList<>(); // {temporal, destino}
        long total=0; int count=0;
        try{
            try(ZipInputStream z=new ZipInputStream(in)){
                ZipEntry e;
                while((e=z.getNextEntry())!=null){
                    if(e.isDirectory())continue;
                    String entry=e.getName().replace('\\','/');
                    String[] parts=entry.split("/");
                    if(parts.length<2)continue;
                    String dir=parts[0];
                    if(!dir.equals("saves")&&!dir.equals("states")
                            &&!dir.equals("covers")&&!dir.equals("notes"))continue;
                    String name=safe(new File(entry).getName());
                    String lower=name.toLowerCase(Locale.ROOT);
                    boolean okExt=dir.equals("saves")?lower.endsWith(".sav")
                        :dir.equals("states")?(lower.endsWith(".state")||lower.endsWith(".png"))
                        :dir.equals("covers")?lower.endsWith(".png")
                        :lower.endsWith(".txt");
                    if(!okExt||name.startsWith("."))continue;
                    File dest=(dir.equals("states")&&parts.length>=3)
                        ?new File(getFilesDir(),"states/"+safe(parts[1])+"/"+name)
                        :new File(getFilesDir(),dir+"/"+name);
                    File tmp=new File(stage,count+"-"+name);
                    long n=copyLimited(z,tmp,64L*1024*1024);
                    total+=n;
                    if(total>512L*1024*1024)throw new IOException("respaldo demasiado grande");
                    if(n==0){ tmp.delete(); continue; }
                    staged.add(new File[]{tmp,dest}); count++;
                    if(count>5000)throw new IOException("respaldo con demasiados archivos");
                }
            }
            if(count==0)throw new IOException(
                "no es un respaldo de Orange (sin saves/estados/carátulas)");
            for(File[] pair:staged){
                pair[1].getParentFile().mkdirs();
                moveAtomic(pair[0],pair[1]);
            }
            return count;
        }finally{ deleteTree(stage); }
    }
    static void moveAtomic(File src,File dest) throws IOException {
        File dir=dest.getParentFile(); dir.mkdirs();
        File tmp=new File(dir,dest.getName()+".tmp-"+System.nanoTime());
        try{
            if(!src.renameTo(tmp)){
                try(InputStream in=new FileInputStream(src)){ copyToFile(in,tmp,Long.MAX_VALUE); }
            }
            if(!tmp.renameTo(dest)){
                File bak=new File(dir,dest.getName()+".bak-"+System.nanoTime());
                boolean movedOld=!dest.exists()||dest.renameTo(bak);
                if(!movedOld||!tmp.renameTo(dest)){
                    if(movedOld&&bak.exists()&&!dest.exists())bak.renameTo(dest);
                    throw new IOException("no se pudo reemplazar "+dest.getName()); }
                bak.delete();
            }
        }finally{ if(tmp.exists())tmp.delete(); }
    }
    static long copyToFile(InputStream in,File out,long max) throws IOException {
        long total=0; byte[] b=new byte[8192]; int n;
        try(FileOutputStream o=new FileOutputStream(out)){
            while((n=in.read(b))>0){ total+=n;
                if(total>max)throw new IOException("archivo demasiado grande");
                o.write(b,0,n); }
            o.flush(); o.getFD().sync();
        }
        return total;
    }
    static long copyLimited(InputStream in,File out,long max) throws IOException {
        try{ return copyToFile(in,out,max); }
        catch(IOException e){ out.delete(); throw e; }
    }
    static String safe(String s){ return s.replaceAll("[^A-Za-z0-9._ -]","_"); }
    static void copy(InputStream in,OutputStream out) throws IOException {
        byte[] b=new byte[8192]; int n; while((n=in.read(b))>0)out.write(b,0,n);
    }
    static void copyLimitedStream(InputStream in,OutputStream out,long max) throws IOException {
        byte[] b=new byte[8192]; int n; long total=0;
        while((n=in.read(b))>0){ total+=n;
            if(total>max)throw new IOException("respuesta demasiado grande");
            out.write(b,0,n); }
    }
    void toast(String s){ Toast.makeText(this,s,Toast.LENGTH_LONG).show(); }
    void showImported(){
        if(lastImported.isEmpty()){ refresh(); return; }
        filter="Todos"; highlightName=lastImported.get(0);
        if(search!=null&&search.getText().length()>0) search.setText("");
        if(pendingFilter!=null){ ui.removeCallbacks(pendingFilter); pendingFilter=null; }
        int extra=lastImported.size()-1;
        refresh(()->{
            status.setText("✓ Importada y visible: "+base(new File(highlightName))
                +(extra>0?" (+"+extra+" más)":"")+" · toca para jugar");
            scrollToHighlight();
        });
    }
    void scrollToHighlight(){
        if(list==null||highlightName==null)return;
        int idx=-1;
        for(int i=0;i<shown.size();i++)
            if(shown.get(i).getName().equals(highlightName)){ idx=i; break; }
        if(idx<0)return;
        final int at=idx;
        list.post(()->{ list.setSelectionFromTop(at,dp(8));
            list.smoothScrollToPositionFromTop(at,dp(8),350); });
    }

    @Override protected void onActivityResult(int req,int res,Intent data){
        super.onActivityResult(req,res,data);
        if(res!=RESULT_OK||data==null){ exportSavFile=null; return; }
        try{
            if(req==REQ_SCAN){ Uri tree=data.getData();
                if(tree==null){ toast("No se eligió carpeta"); refresh(); return; }
                int flags=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    |Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                try{ getContentResolver().takePersistableUriPermission(tree,flags); }
                catch(Exception ignored){}
                prefs.edit().putString("scan_tree",tree.toString()).apply();
                lastImported.clear(); scanTreeAsync(tree); return; }
            // Todo lo demás (importar ZIP/ROMs, parche, HD pack, respaldo)
            // va en hilo fondo: antes corría en el hilo principal y un ZIP
            // grande congelaba la biblioteca hasta el aviso de Android.
            if(importing){ toast("Espera: ya estoy importando…"); return; }
            importing=true;
            if(status!=null)status.setText("Importando… no cierres Orange NES+SNES");
            final Intent result=data;
            new Thread(()->{
                String message=null; int imported=0;
                try{
                    if(req==REQ_EXPORT){
                        File sav=exportSavFile; exportSavFile=null;
                        int count=-1;
                        try(OutputStream o=getContentResolver().openOutputStream(result.getData())){
                            if(o==null)throw new IOException("no se pudo abrir el destino");
                            if(sav!=null){ try(InputStream in=new FileInputStream(sav)){copy(in,o);} }
                            else count=writeBackup(o);
                        }
                        message=count==0?"Respaldo exportado, pero aún no había saves/estados/carátulas"
                            :count>0?"Respaldo exportado ✓ ("+count+" archivos)":"Exportado ✓";
                    } else if(req==REQ_HDPACK){
                        if(result.getData()!=null)message=importHdPack(result.getData());
                    } else {
                        if(req==REQ_IMPORT||req==REQ_PATCH) lastImported.clear();
                        List<Uri> uris=new ArrayList<>();
                        if(result.getClipData()!=null)
                            for(int i=0;i<result.getClipData().getItemCount();i++)
                                uris.add(result.getClipData().getItemAt(i).getUri());
                        else if(result.getData()!=null) uris.add(result.getData());
                        int n=0; lastConverted=0; lastFreedBytes=0;
                        for(Uri u:uris){
                            if(req==REQ_IMPORT) takePersistable(u);
                            if(req==REQ_COVER){ if(importCover(u))n++; }
                            else if(req==REQ_PATCH){ message=applyPatchFile(u); n++; }
                            else if(req==REQ_IMPORT_ZIP){
                                try(InputStream in=getContentResolver().openInputStream(u)){
                                    if(in==null)throw new IOException("no se pudo abrir el respaldo");
                                    n+=readBackup(in); }
                            } else n+=importUri(u);
                        }
                        imported=n;
                        if(message==null||message.isEmpty())
                            message=n>0?(req==REQ_IMPORT_ZIP
                                ?"Respaldo importado ✓ ("+n+" archivos)"
                                :"Importado: "+n+(lastConverted>0?" · 🧹 "+lastConverted
                                    +" copia(s) liberadas ("+formatBytes(lastFreedBytes)+")":""))
                                :"Nada importado: formato no válido, archivo vacío o imagen dañada";
                    }
                }catch(Exception e){ message="Error: "+e.getMessage(); }
                final String done=message; final int doneN=imported;
                runOnUiThread(()->{ importing=false;
                    if(isFinishing()||isDestroyed())return;
                    if(done!=null&&!done.isEmpty())toast(done);
                    if((req==REQ_IMPORT||req==REQ_PATCH)&&doneN>0)showImported();
                    else refresh();
                });
            },"orange-import").start();
        }catch(Exception e){ importing=false; toast("Error: "+e.getMessage()); }
    }
    String displayName(Uri u){
        try(Cursor c=getContentResolver().query(u,null,null,null,null)){
            if(c!=null&&c.moveToFirst()){
                int i=c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if(i>=0)return c.getString(i);
            }
        }catch(Exception ignored){}
        return "rom.nes";
    }
    void takePersistable(Uri u){
        try{ getContentResolver().takePersistableUriPermission(u,
            Intent.FLAG_GRANT_READ_URI_PERMISSION); }catch(Exception ignored){}
    }
    static String formatBytes(long n){
        if(n<1024)return n+" B";
        if(n<1024*1024)return (n/1024)+" KB";
        return String.format(Locale.ROOT,"%.1f MB",n/1048576.0);
    }
    long querySize(Uri u){
        try(Cursor c=getContentResolver().query(u,null,null,null,null)){
            if(c!=null&&c.moveToFirst()){
                int i=c.getColumnIndex(OpenableColumns.SIZE);
                if(i>=0&&!c.isNull(i))return c.getLong(i);
            }
        }catch(Exception ignored){}
        if("file".equals(u.getScheme())&&u.getPath()!=null)
            return new File(u.getPath()).length();
        return -1;
    }
    long crc32File(File f){
        CRC32 crc=new CRC32(); byte[] buf=new byte[65536];
        try(InputStream in=new FileInputStream(f)){ int n;
            while((n=in.read(buf))>0)crc.update(buf,0,n);
            return crc.getValue();
        }catch(Exception e){ return -1; }
    }
    long crc32Uri(Uri u){
        CRC32 crc=new CRC32(); byte[] buf=new byte[65536];
        try(InputStream in=getContentResolver().openInputStream(u)){
            if(in==null)return -1; int n;
            while((n=in.read(buf))>0)crc.update(buf,0,n);
            return crc.getValue();
        }catch(Exception e){ return -1; }
    }
    void recordImport(File dst){
        if(!lastImported.contains(dst.getName()))lastImported.add(dst.getName());
    }
    /**
     * Referencia ligera al archivo original: la ROM no se copia ni se
     * descomprime en datos. Una copia interna antigua solo se libera si
     * tamaño y CRC coinciden con el original verificado.
     * Devuelve 1 nueva/convertida, 0 ya existía, -1 no se pudo.
     */
    int addReference(String name,String kind,Uri source,String entry,
                     long size,long crc){
        String clean=safe(new File(name.replace('\\','/')).getName());
        if(clean.isEmpty()||size>RomRef.MAX_ROM_BYTES)return -1;
        RomRef ref=new RomRef(kind,source.toString(),entry,size,crc);
        File dir=new File(romsDir(),isSnes(new File(clean))?"snes":"nes");
        dir.mkdirs();
        File[] all=dir.listFiles();
        if(all!=null)for(File f:all){
            RomRef old=RomRef.read(f);
            if(old!=null&&old.source.equals(ref.source)&&old.entry.equals(ref.entry)){
                recordImport(f); return 0; }
        }
        File dst=new File(dir,clean);
        if(!dst.exists()){
            if(ref.writeTo(dst)){ recordImport(dst); return 1; }
            return -1;
        }
        RomRef oldRef=RomRef.read(dst);
        if(oldRef!=null){
            if(size<=0||oldRef.size<=0||oldRef.size==size){
                if(ref.writeTo(dst)){ recordImport(dst); return 0; }
                return -1;
            }
            return addReferenceUnique(dir,clean,ref);
        }
        if(size>0&&dst.length()==size&&crc>=0&&crc32File(dst)==crc){
            long freed=dst.length();
            if(ref.writeTo(dst)){
                lastConverted++; lastFreedBytes+=Math.max(0,freed-dst.length());
                recordImport(dst); return 1;
            }
            return -1;
        }
        return addReferenceUnique(dir,clean,ref);
    }
    int addReferenceUnique(File dir,String clean,RomRef ref){
        int dot=clean.lastIndexOf('.');
        String b=dot>0?clean.substring(0,dot):clean;
        String ext=dot>0?clean.substring(dot):"";
        for(int i=2;i<100;i++){
            File alt=new File(dir,b+" ("+i+")"+ext);
            if(!alt.exists()){
                if(ref.writeTo(alt)){ recordImport(alt); return 1; }
                return -1;
            }
            RomRef old=RomRef.read(alt);
            if(old!=null&&old.source.equals(ref.source)&&old.entry.equals(ref.entry)){
                recordImport(alt); return 0; }
        }
        return -1;
    }
    int importUri(Uri u) throws IOException { return importUri(u,null); }
    int importUri(Uri u,String knownName) throws IOException {
        String name=knownName!=null?knownName:displayName(u);
        String low=name.toLowerCase(Locale.ROOT);
        if(low.endsWith(".zip"))return referenceZip(u);
        if(isRom(name)){
            long size=querySize(u);
            if(size>RomRef.MAX_ROM_BYTES)throw new IOException("ROM demasiado grande: "+name);
            File dir=new File(romsDir(),isSnes(new File(name))?"snes":"nes");
            File dst=new File(dir,safe(new File(name).getName()));
            long crc=dst.isFile()&&!RomRef.isRef(dst)&&size>0&&dst.length()==size
                ?crc32Uri(u):-1;
            int added=addReference(name,"raw",u,"",size,crc);
            if(added<0)throw new IOException("no se pudo registrar "+name);
            return 1;
        }
        try(InputStream in=getContentResolver().openInputStream(u)){
            if(in==null)return 0;
            if(isMsuFile(name)){ saveMsuFile(name,in); return 1; }
            if(isImage(name))return saveCover(name,in)?1:0;
        }
        return 0;
    }
    /** ZIP sin duplicar: índice por directorio central, sin descomprimir
     *  juegos. Solo carátulas pequeñas y packs MSU-1 se extraen como antes. */
    int referenceZip(Uri u) throws IOException {
        List<ZipIndex.Entry> entries=null;
        try{
            if("file".equals(u.getScheme())&&u.getPath()!=null){
                try(java.io.RandomAccessFile raf=
                        new java.io.RandomAccessFile(new File(u.getPath()),"r")){
                    entries=ZipIndex.read(raf.getChannel()); }
            }else{
                android.os.ParcelFileDescriptor pfd=
                    getContentResolver().openFileDescriptor(u,"r");
                if(pfd!=null)try(android.os.ParcelFileDescriptor closeMe=pfd;
                        FileInputStream in=new FileInputStream(pfd.getFileDescriptor())){
                    entries=ZipIndex.read(in.getChannel()); }
            }
        }catch(Exception ignored){ entries=null; }
        if(entries!=null){
            int n=0; boolean extras=false;
            if(entries.size()>3000)throw new IOException("ZIP con demasiados archivos");
            for(ZipIndex.Entry e:entries){
                String en=new File(e.name.replace('\\','/')).getName();
                if(isRom(en)){
                    if(e.size<=0||e.size>RomRef.MAX_ROM_BYTES)continue;
                    if(addReference(en,"zip",u,e.name,e.size,e.crc)>=0)n++;
                }else if(isMsuFile(en)||isImage(en))extras=true;
            }
            if(extras)n+=extractZipExtras(u);
            return n;
        }
        // Respaldo por flujo (ZIP64/sin seek): descarta bytes de ROM tras
        // medir tamaño+CRC; tampoco guarda copias.
        int n=0,count=0;
        try(InputStream raw=getContentResolver().openInputStream(u)){
            if(raw==null)return 0;
            ZipInputStream z=new ZipInputStream(raw); ZipEntry e;
            byte[] buf=new byte[65536];
            while((e=z.getNextEntry())!=null){
                if(e.isDirectory())continue;
                if(++count>3000)throw new IOException("ZIP con demasiados archivos");
                String en=new File(e.getName().replace('\\','/')).getName();
                if(isRom(en)){
                    CRC32 crc=new CRC32(); long total=0; int r;
                    while((r=z.read(buf))>0){ total+=r;
                        if(total>RomRef.MAX_ROM_BYTES)break; crc.update(buf,0,r); }
                    if(total>0&&total<=RomRef.MAX_ROM_BYTES
                        &&addReference(en,"zip",u,e.getName(),total,crc.getValue())>=0)n++;
                }else if(isMsuFile(en)){ saveMsuFile(en,z); n++; }
                else if(isImage(en)&&saveCover(en,z))n++;
            }
        }
        return n;
    }
    int extractZipExtras(Uri u){
        int n=0;
        try(InputStream raw=getContentResolver().openInputStream(u)){
            if(raw==null)return 0;
            ZipInputStream z=new ZipInputStream(raw); ZipEntry e;
            while((e=z.getNextEntry())!=null){
                if(e.isDirectory())continue;
                String en=new File(e.getName().replace('\\','/')).getName();
                try{
                    if(isMsuFile(en)){ saveMsuFile(en,z); n++; }
                    else if(isImage(en)&&saveCover(en,z))n++;
                }catch(Exception ignored){}
            }
        }catch(Exception ignored){}
        return n;
    }
    /** Limpieza visible: temporales + convertir copias a referencias. */
    void showFreeSpace(){
        long internal=0,referenced=0; int copies=0,refs=0;
        List<File> all=new ArrayList<>(); collectInto(romsDir(),all);
        for(File f:all){
            if(RomRef.isRef(f)){ refs++; referenced+=Math.max(0,RomRef.displaySize(f)); }
            else{ copies++; internal+=f.length(); }
        }
        String msg="ZIP y ROMs se leen desde tu archivo original, sin "
            +"descomprimirlos ni duplicarlos en los datos de Orange NES+SNES.\n\n"
            +"🔗 Referencias sin duplicar: "+refs+" juego(s) · "
            +formatBytes(referenced)+" en tus archivos originales\n"
            +"💾 Copias internas antiguas: "+copies+" juego(s) · "
            +formatBytes(internal)+" ocupando datos de la app\n\n"
            +"«Liberar espacio» borra temporales de caché y reescanea tu "
            +"carpeta: cada copia que coincida con su ZIP/ROM original "
            +"(tamaño y CRC) se convierte en referencia y se libera su "
            +"espacio. No se borran originales, partidas ni estados. "
            +"Si mueves o borras el original, ese juego pedirá reimportarlo.";
        showDlg(new AlertDialog.Builder(this)
            .setTitle("🧹 Liberar espacio · ZIP sin duplicar")
            .setMessage(msg)
            .setPositiveButton("Liberar espacio",(d,w)->{
                new Thread(()->{
                    long freed=RomLoader.cleanupTemps(this);
                    runOnUiThread(()->{
                        if(freed>0)toast("🧹 Temporales borrados: "+formatBytes(freed));
                        String tree=prefs.getString("scan_tree","");
                        if(!tree.isEmpty()){
                            lastImported.clear(); scanTreeAsync(Uri.parse(tree));
                        }else{
                            toast("Elige la carpeta de tus ZIP/ROM originales para convertir copias");
                            startActivityForResult(
                                new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),REQ_SCAN);
                        }
                    });
                }).start();
            })
            .setNegativeButton("Cancelar",null));
    }
    boolean isRom(String n){ n=n.toLowerCase(Locale.ROOT);
        for(String e:EXT) if(n.endsWith(e))return true; return false; }
    boolean isImage(String n){ n=n.toLowerCase(Locale.ROOT);
        return n.endsWith(".png")||n.endsWith(".jpg")||n.endsWith(".jpeg")||n.endsWith(".webp"); }
    boolean isMsuFile(String n){ n=n.toLowerCase(Locale.ROOT);
        return n.endsWith(".msu")||n.endsWith(".pcm"); }
    void saveMsuFile(String name,InputStream in) throws IOException {
        File dir=new File(romsDir(),"snes"); dir.mkdirs();
        File dest=new File(dir,safe(name));
        File tmp=new File(dir,dest.getName()+".tmp-"+System.nanoTime());
        try{
            long n=copyLimited(in,tmp,512L*1024*1024);
            if(n==0)throw new IOException("archivo MSU-1 vacío: "+name);
            moveAtomic(tmp,dest);
        }finally{ if(tmp.exists())tmp.delete(); }
        Extras.unlock(this,"pack");
    }
    String importHdPack(Uri u) throws IOException {
        if(coverTarget==null)return "";
        File target=coverTarget; coverTarget=null;
        File tmp=new File(getCacheDir(),"hdpack-tmp-"+System.nanoTime()); tmp.mkdirs();
        try{
            try(InputStream in=getContentResolver().openInputStream(u)){
                if(in==null)throw new IOException("no se pudo abrir el ZIP");
                ZipInputStream z=new ZipInputStream(in); ZipEntry e; int entries=0; long total=0;
                while((e=z.getNextEntry())!=null){
                    if(++entries>5000)throw new IOException("HD pack con demasiados archivos");
                    String name=e.getName().replace('\\','/');
                    if(name.contains("..")||name.startsWith("/"))continue;
                    File out=new File(tmp,name);
                    if(e.isDirectory()){out.mkdirs();continue;}
                    out.getParentFile().mkdirs();
                    total+=copyLimited(z,out,128L*1024*1024);
                    if(total>1024L*1024*1024)throw new IOException("HD pack demasiado grande");
                }
            }
            File hires=findFile(tmp,"hires.txt",0);
            if(hires==null)return "HD pack inválido: falta hires.txt";
            // Montar el pack nuevo aparte y cambiarlo de golpe: si algo falla
            // el pack anterior sigue intacto (antes se borraba primero).
            File parent=new File(getFilesDir(),"system/HdPacks"); parent.mkdirs();
            File staged=new File(parent,".staged-"+System.nanoTime());
            staged.mkdirs(); copyTree(hires.getParentFile(),staged);
            if(!new File(staged,"hires.txt").isFile()){
                deleteTree(staged); return "HD pack inválido: falta hires.txt"; }
            File dest=new File(parent,base(target));
            File old=new File(parent,".old-"+System.nanoTime());
            boolean movedOld=!dest.exists()||dest.renameTo(old);
            if(!movedOld||!staged.renameTo(dest)){
                if(movedOld&&old.exists()&&!dest.exists())old.renameTo(dest);
                deleteTree(staged);
                return "No se pudo instalar el HD pack (el anterior se conserva)";
            }
            deleteTree(old);
            Extras.unlock(this,"pack");
            return "HD pack importado ✓ para "+base(target);
        }finally{ deleteTree(tmp); }
    }
    File findFile(File d,String name,int depth){
        if(depth>4||d==null)return null;
        File[] fs=d.listFiles(); if(fs==null)return null;
        for(File f:fs)if(f.isFile()&&f.getName().equalsIgnoreCase(name))return f;
        for(File f:fs)if(f.isDirectory()){File r=findFile(f,name,depth+1);if(r!=null)return r;}
        return null;
    }
    void copyTree(File src,File dst) throws IOException {
        File[] fs=src.listFiles(); if(fs==null)return;
        for(File f:fs){ File out=new File(dst,f.getName());
            if(f.isDirectory()){out.mkdirs();copyTree(f,out);}
            else try(InputStream in=new FileInputStream(f);
                     OutputStream o=new FileOutputStream(out)){copy(in,o);} }
    }
    void deleteTree(File f){
        if(f==null||!f.exists())return;
        File[] fs=f.listFiles(); if(fs!=null)for(File c:fs)deleteTree(c);
        f.delete();
    }
    void saveRom(String name,InputStream in) throws IOException {
        File dir=new File(romsDir(),isSnes(new File(name))?"snes":"nes"); dir.mkdirs();
        String clean=safe(name);
        File tmp=new File(dir,clean+".tmp-"+System.nanoTime());
        try{
            long n=copyLimited(in,tmp,32L*1024*1024);
            if(n==0)throw new IOException("ROM vacía: "+name);
            // Atómico + sin pisar otra ROM distinta con el mismo nombre
            // (p. ej. al escanear subcarpetas): si ya existe una con otro
            // tamaño se guarda como "nombre (2).ext". Reimportar la misma
            // (mismo tamaño) sí reemplaza, de golpe y sin dejarla truncada.
            File dest=new File(dir,clean);
            if(dest.isFile()&&dest.length()!=n){
                String b=base(new File(clean));
                String ext=clean.substring(clean.lastIndexOf('.'));
                for(int i=2;i<100;i++){
                    File cand=new File(dir,b+" ("+i+")"+ext);
                    if(!cand.isFile()||cand.length()==n){ dest=cand; break; }
                }
            }
            moveAtomic(tmp,dest);
            if(!lastImported.contains(dest.getName())) lastImported.add(dest.getName());
        }finally{ if(tmp.exists())tmp.delete(); }
    }
    boolean saveCover(String name,InputStream in) throws IOException {
        String b=name.substring(0,name.lastIndexOf('.'));
        return saveCoverTo(new File(getFilesDir(),"covers/"+safe(b)+".png"),in);
    }
    boolean saveCoverTo(File dest,InputStream in) throws IOException {
        // Leer con límite y decodificar reducida: una imagen enorme ya no
        // puede agotar la memoria ni dejar una carátula a medias.
        ByteArrayOutputStream bos=new ByteArrayOutputStream();
        byte[] buf=new byte[8192]; int n; long total=0;
        while((n=in.read(buf))>0){ total+=n;
            if(total>16L*1024*1024)return false; bos.write(buf,0,n); }
        byte[] data=bos.toByteArray(); if(data.length==0)return false;
        BitmapFactory.Options o=new BitmapFactory.Options(); o.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,o);
        if(o.outWidth<=0||o.outHeight<=0)return false;
        int sample=1; while(o.outWidth/sample>512||o.outHeight/sample>640)sample*=2;
        o.inJustDecodeBounds=false; o.inSampleSize=sample;
        Bitmap bmp=BitmapFactory.decodeByteArray(data,0,data.length,o);
        if(bmp==null)return false;
        dest.getParentFile().mkdirs();
        File tmp=new File(dest.getParentFile(),dest.getName()+".tmp-"+System.nanoTime());
        try{
            boolean ok;
            try(OutputStream out=new FileOutputStream(tmp)){
                ok=bmp.compress(Bitmap.CompressFormat.PNG,100,out); }
            if(!ok||tmp.length()==0)return false;
            moveAtomic(tmp,dest); return true;
        }finally{ if(tmp.exists())tmp.delete(); bmp.recycle(); }
    }
    String applyPatchFile(Uri u) throws Exception {
        if(coverTarget==null)return "";
        String name=displayName(u);
        byte[] rom=RomLoader.load(this,coverTarget); // desde el original, sin duplicar
        byte[] patch;
        try(InputStream in=getContentResolver().openInputStream(u)){patch=Extras.readAll(in);}
        byte[] out=PatchLogic.applyPatch(rom,patch,name);
        String ext=coverTarget.getName().substring(coverTarget.getName().lastIndexOf('.'));
        File dir=new File(romsDir(),isSnes(coverTarget)?"snes":"nes"); dir.mkdirs();
        File dest=new File(dir,safe(base(coverTarget)+" (parcheado)"+ext));
        EmulatorActivity.writeAll(dest,out);
        if(!lastImported.contains(dest.getName())) lastImported.add(dest.getName());
        coverTarget=null; Extras.unlock(this,"patch");
        return "ROM parcheada creada: "+dest.getName()+" (original intacta)";
    }
    boolean importCover(Uri u) throws IOException {
        if(coverTarget==null)return false;
        File target=coverTarget; coverTarget=null;
        try(InputStream in=getContentResolver().openInputStream(u)){
            if(in==null)return false;
            boolean ok=saveCoverTo(
                new File(getFilesDir(),"covers/"+base(target)+".png"),in);
            if(ok)coverCache.evictAll();
            return ok;
        }
    }
    void scanTreeAsync(Uri tree){
        setDrawer(false,false); // biblioteca visible detrás: nunca pantalla negra
        scanCancel=false; scanSeen=0; scanImported=0; scanErrors=0; scanSkipped=0;
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22),dp(18),dp(22),dp(10));
        box.setBackground(roundBg(Color.rgb(27,25,37),Color.rgb(90,72,40)));
        box.addView(label("🔎 Escaneando carpeta…",18,Color.WHITE,true));
        ProgressBar bar=new ProgressBar(this); bar.setIndeterminate(true);
        LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(-1,dp(28));
        blp.setMargins(0,dp(12),0,dp(8)); box.addView(bar,blp);
        scanProgress=label("Buscando ROMs NES/SNES…",14,Color.rgb(205,200,222),false);
        box.addView(scanProgress);
        Button cancel=btn("Cancelar escaneo",v->{ scanCancel=true;
            if(scanProgress!=null)scanProgress.setText("Cancelando…"); });
        LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(-1,dp(48));
        clp.setMargins(0,dp(14),0,0); cancel.setLayoutParams(clp); box.addView(cancel);
        scanDialog=new AlertDialog.Builder(this).setView(box).setCancelable(false).create();
        scanDialog.show();
        if(scanDialog.getWindow()!=null)
            scanDialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        final long deadline=System.currentTimeMillis()+180000; // 3 min máximo
        new Thread(()->{
            String error=null;
            try{
                String docId=DocumentsContract.getTreeDocumentId(tree);
                scanDoc(tree,docId,0,deadline);
            }catch(Exception e){ error=e.getMessage(); }
            final String err=error;
            runOnUiThread(()->{
                if(scanDialog!=null&&scanDialog.isShowing())scanDialog.dismiss();
                scanDialog=null;
                if(isFinishing())return;
                String detail=" · revisados "+scanSeen
                    +(scanSkipped>0?" · "+scanSkipped+" omitidos (vacíos/sin ROMs)":"")
                    +(scanErrors>0?" · "+scanErrors+" con error":"");
                if(scanCancel) toast("Escaneo cancelado · "+scanImported+" importadas"+detail);
                else if(System.currentTimeMillis()>deadline)
                    toast("Escaneo detenido por tiempo (3 min) · "+scanImported+" importadas"+detail);
                else if(err!=null) toast("Error escaneando carpeta: "+err
                    +" · "+scanImported+" importadas"+detail);
                else toast("Escaneo listo: "+scanImported+" importadas"+detail);
                if(scanImported>0) showImported(); else refresh();
            });
        },"orange-scan").start();
    }
    void scanDoc(Uri tree,String docId,int depth,long deadline){
        if(depth>6||scanCancel||System.currentTimeMillis()>deadline)return;
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,docId);
        try(Cursor c=getContentResolver().query(children,
            new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                         DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                         DocumentsContract.Document.COLUMN_MIME_TYPE},null,null,null)){
            if(c==null){ scanErrors++; return; }
            while(c.moveToNext()){
                if(scanCancel||System.currentTimeMillis()>deadline)return;
                String id=c.getString(0), name=c.getString(1), mime=c.getString(2);
                if(DocumentsContract.Document.MIME_TYPE_DIR.equals(mime))
                    scanDoc(tree,id,depth+1,deadline);
                else if(name!=null&&(isRom(name)||isMsuFile(name)
                        ||name.toLowerCase(Locale.ROOT).endsWith(".zip"))){
                    // Solo ROMs/MSU/ZIP: decodificar cada imagen de la carpeta
                    // en el escaneo era lento y podía congelar la pantalla.
                    scanSeen++;
                    if(scanSeen%5==0||scanSeen<5){
                        final int seen=scanSeen, imp=scanImported; final String nm=name;
                        runOnUiThread(()->{ if(scanProgress!=null)
                            scanProgress.setText("Revisados "+seen+" · importadas "+imp+"\n"+nm); });
                    }
                    Uri doc=DocumentsContract.buildDocumentUriUsingTree(tree,id);
                    // Nombre conocido del cursor: sin re-consultar (si la
                    // consulta fallaba todo se importaba como "rom.nes")
                    try{ int got=importUri(doc,name);
                        if(got>0)scanImported+=got; else scanSkipped++; }
                    catch(Exception e){ scanErrors++; }
                }
            }
        }catch(Exception e){ scanErrors++; }
    }
    @Override protected void onResume(){ super.onResume();
        if(firstResume){ firstResume=false; return; } // onCreate ya carga la biblioteca
        if(list!=null) refresh(this::scrollToHighlight); }
    @Override protected void onDestroy(){
        scanCancel=true; // no seguir importando con la pantalla destruida
        if(scanDialog!=null&&scanDialog.isShowing())scanDialog.dismiss();
        scanDialog=null;
        if(openDlg!=null&&openDlg.isShowing())openDlg.dismiss();
        openDlg=null;
        if(pendingFilter!=null) ui.removeCallbacks(pendingFilter);
        coverExec.shutdownNow(); super.onDestroy(); }
}
