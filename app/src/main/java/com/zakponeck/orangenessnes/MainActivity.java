package com.zakponeck.orangenessnes;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.util.LruCache;
import android.net.Uri;
import android.os.*;
import android.util.Base64;
import android.provider.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

public class MainActivity extends Activity {
    static final int REQ_IMPORT=1, REQ_SCAN=2, REQ_COVER=3, REQ_EXPORT=4, REQ_IMPORT_ZIP=5, REQ_PATCH=6;
    static final String[] EXT={".nes",".fds",".unf",".unif",".sfc",".smc",".fig",".swc",".bs"};
    List<File> games=new ArrayList<>(), shown=new ArrayList<>();
    String filter="Todos"; File coverTarget;
    EditText search; ListView list; TextView status; SharedPreferences prefs;
    BaseAdapter adapter; final List<Button> chipBtns=new ArrayList<>();
    // Carátulas en caché (antes se decodificaba/creaba un bitmap 300x380 por fila y por refresco)
    final LruCache<String,Bitmap> coverCache=new LruCache<String,Bitmap>(8*1024*1024){
        protected int sizeOf(String k,Bitmap b){return b.getByteCount();}};

    int dp(float v){ return Math.round(v*getResources().getDisplayMetrics().density); }
    File romsDir(){ File f=new File(getFilesDir(),"roms"); f.mkdirs(); return f; }
    static boolean isSnes(File f){ String n=f.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".sfc")||n.endsWith(".smc")||n.endsWith(".fig")||n.endsWith(".swc")||n.endsWith(".bs"); }
    static String base(File f){ String n=f.getName(); int i=n.lastIndexOf('.'); return i>0?n.substring(0,i):n; }
    static String system(File f){ return isSnes(f)?"SNES":"NES"; }

    @Override protected void onCreate(Bundle b){
        super.onCreate(b); prefs=getSharedPreferences("orange",MODE_PRIVATE);
        LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(24,20,28));
        root.setPadding(dp(16),dp(20),dp(16),dp(12));
        // Insets reales (barra de estado/navegación/corte de pantalla): nada queda tapado
        root.setOnApplyWindowInsetsListener((v,in)->{
            v.setPadding(dp(16)+in.getSystemWindowInsetLeft(),dp(16)+in.getSystemWindowInsetTop(),
                dp(16)+in.getSystemWindowInsetRight(),dp(12)+in.getSystemWindowInsetBottom());
            return in; });
        TextView title=new TextView(this); title.setText("🍊 Orange NES+SNES");
        title.setTextColor(Color.WHITE); title.setTextSize(28); title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        TextView sub=new TextView(this);
        sub.setText("NES con FCEUmm · SNES con bsnes-mercury · sin juegos ni BIOS incluidos");
        sub.setTextColor(Color.rgb(255,183,120)); sub.setTextSize(14); root.addView(sub);
        LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(btn("＋ ROMs",v->pick(REQ_IMPORT,true)));
        row.addView(btn("🔎 Carpeta",v->{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE); startActivityForResult(i,REQ_SCAN); }));
        row.addView(btn("☁ Sync",v->syncDialog()));
        row.addView(btn("⚙ Ajustes",v->settings()));
        root.addView(row);
        LinearLayout row2=new LinearLayout(this); row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.addView(btn("📊 Estadísticas",v->Extras.showStats(this,games)));
        row2.addView(btn("🏅 Logros",v->Extras.showAchievements(this)));
        root.addView(row2);
        LinearLayout chips=new LinearLayout(this); chips.setOrientation(LinearLayout.HORIZONTAL);
        for(String f:new String[]{"Todos","NES","SNES","★ Favoritos"}){
            Button c=btn(f,v->{filter=f; applyFilter();}); chipBtns.add(c); chips.addView(c); }
        root.addView(chips);
        search=new EditText(this); search.setHint("Buscar juego…"); search.setTextColor(Color.WHITE);
        search.setMinHeight(dp(52)); search.setContentDescription("Buscar juego");
        search.setHintTextColor(Color.GRAY); search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){ applyFilter(); }
            public void afterTextChanged(Editable s){} });
        root.addView(search);
        status=new TextView(this); status.setTextColor(Color.LTGRAY);
        status.setTextSize(14); status.setPadding(dp(4),dp(6),dp(4),dp(6)); root.addView(status);
        list=new ListView(this); list.setDividerHeight(dp(6));
        list.setCacheColorHint(Color.TRANSPARENT); list.setFastScrollEnabled(true);
        adapter=makeAdapter(); list.setAdapter(adapter);
        list.setOnItemClickListener((p,v,i,id)->play(shown.get(i)));
        list.setOnItemLongClickListener((p,v,i,id)->{ gameMenu(shown.get(i)); return true; });
        root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root); refresh();
        String playPath=getIntent()==null?null:getIntent().getStringExtra("play");
        if(playPath!=null){ File pf=new File(playPath); if(pf.isFile())play(pf); }
    }
    GradientDrawable roundBg(int fill,int stroke){
        GradientDrawable g=new GradientDrawable(); g.setColor(fill);
        g.setCornerRadius(dp(16)); g.setStroke(dp(1),stroke); return g; }
    void styleBtn(Button b,boolean selected){
        b.setBackground(roundBg(selected?Color.rgb(255,122,26):Color.rgb(52,42,60),
            selected?Color.rgb(255,183,120):Color.rgb(120,96,140)));
        b.setTextColor(selected?Color.rgb(28,16,4):Color.WHITE); }
    Button btn(String t,View.OnClickListener l){
        Button b=new Button(this); b.setText(t); b.setAllCaps(false);
        b.setMinHeight(dp(52)); b.setMinimumWidth(dp(48));
        b.setMaxLines(2); b.setEllipsize(null); b.setPadding(dp(6),dp(6),dp(6),dp(6));
        b.setContentDescription(t); b.setTextSize(15); styleBtn(b,false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
        lp.setMargins(dp(3),dp(5),dp(3),dp(5));
        b.setLayoutParams(lp); return b;
    }
    void pick(int req,boolean multiple){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*"); i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multiple);
        startActivityForResult(i,req);
    }
    void refresh(){ coverCache.evictAll(); // reescanea disco (importar/volver a la app) y luego filtra
        games.clear(); collect(romsDir());
        Collections.sort(games,(a,b)->a.getName().compareToIgnoreCase(b.getName()));
        applyFilter();
    }
    void applyFilter(){ // buscar/filtrar NO toca disco: fluido con bibliotecas grandes
        if(list==null||status==null)return;
        String q=search==null?"":search.getText().toString().toLowerCase(Locale.ROOT).trim();
        shown.clear();
        for(File f:games){
            if(filter.equals("NES")&&isSnes(f)) continue;
            if(filter.equals("SNES")&&!isSnes(f)) continue;
            if(filter.equals("★ Favoritos")&&!prefs.getBoolean("fav_"+f.getName(),false)) continue;
            if(!q.isEmpty()&&!f.getName().toLowerCase(Locale.ROOT).contains(q)) continue;
            shown.add(f);
        }
        String[] names={"Todos","NES","SNES","★ Favoritos"};
        for(int i=0;i<chipBtns.size()&&i<names.length;i++) styleBtn(chipBtns.get(i),filter.equals(names[i]));
        status.setText(games.isEmpty()
            ? "Sin juegos todavía · toca ＋ ROMs para importar tus copias (NES/SNES, también en ZIP)"
            : shown.isEmpty() ? "Ningún juego coincide con «"+filter+"» / la búsqueda"
            : shown.size()+" juego"+(shown.size()==1?"":"s")+" · "+filter+" · toca para jugar, mantén para opciones");
        if(adapter!=null)adapter.notifyDataSetChanged();
    }
    static class Holder{ImageView img;TextView name,meta;Button play;LinearLayout row;}
    BaseAdapter makeAdapter(){
        return new BaseAdapter(){
            public int getCount(){return shown.size();}
            public Object getItem(int i){return shown.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View v,ViewGroup p){
                File f=shown.get(i); Holder h;
                if(v==null){ // crear una vez y reciclar al hacer scroll
                    h=new Holder();
                    h.row=new LinearLayout(MainActivity.this);
                    h.row.setOrientation(LinearLayout.HORIZONTAL);
                    h.row.setPadding(dp(10),dp(10),dp(10),dp(10)); h.row.setMinimumHeight(dp(64));
                    h.row.setBackground(roundBg(Color.rgb(42,34,48),Color.rgb(96,76,112)));
                    h.img=new ImageView(MainActivity.this);
                    h.img.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    h.row.addView(h.img,new LinearLayout.LayoutParams(dp(56),dp(72)));
                    LinearLayout col=new LinearLayout(MainActivity.this);
                    col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(12),dp(2),dp(2),dp(2));
                    h.name=new TextView(MainActivity.this);
                    h.name.setTextColor(Color.WHITE); h.name.setTextSize(18); h.name.setMaxLines(2);
                    h.name.setEllipsize(TextUtils.TruncateAt.END); col.addView(h.name);
                    h.meta=new TextView(MainActivity.this);
                    h.meta.setTextColor(Color.rgb(255,183,120)); h.meta.setTextSize(14); col.addView(h.meta);
                    h.play=new Button(MainActivity.this); h.play.setText("▶ Jugar"); h.play.setAllCaps(false);
                    h.play.setMinHeight(dp(48)); h.play.setMaxLines(1); styleBtn(h.play,true);
                    col.addView(h.play);
                    h.row.addView(col,new LinearLayout.LayoutParams(0,-2,1));
                    h.row.setTag(h); v=h.row;
                } else h=(Holder)v.getTag();
                h.row.setContentDescription(base(f)+", "+system(f));
                h.img.setImageBitmap(cover(f));
                h.img.setContentDescription("Carátula de "+base(f));
                h.name.setText((prefs.getBoolean("fav_"+f.getName(),false)?"★ ":"")+base(f));
                long mins=prefs.getLong("time_"+f.getName(),0)/60000;
                int states=0; File sd=new File(getFilesDir(),"states/"+base(f));
                if(sd.isDirectory()&&sd.list()!=null) for(String s:sd.list()) if(s.endsWith(".state")) states++;
                h.meta.setText(system(f)+" · "+(f.length()/1024)+" KB · estados "+states+"/10 · jugado "+mins+" min");
                h.play.setContentDescription("Jugar "+base(f));
                h.play.setOnClickListener(x->play(f));
                return v;
            }
        };
    }
    void collect(File d){
        File[] fs=d.listFiles(); if(fs==null)return;
        for(File f:fs){ if(f.isDirectory()) collect(f);
            else { String n=f.getName().toLowerCase(Locale.ROOT);
                for(String e:EXT) if(n.endsWith(e)){ games.add(f); break; } } }
    }
    Bitmap cover(File f){
        String key=f.getAbsolutePath();
        Bitmap cached=coverCache.get(key); if(cached!=null)return cached;
        File c=new File(getFilesDir(),"covers/"+base(f)+".png");
        Bitmap b=null;
        if(c.isFile()){
            BitmapFactory.Options o=new BitmapFactory.Options(); o.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(c.getAbsolutePath(),o);
            int sample=1; while(o.outWidth/sample>224||o.outHeight/sample>288)sample*=2;
            o.inJustDecodeBounds=false; o.inSampleSize=sample;
            b=BitmapFactory.decodeFile(c.getAbsolutePath(),o);
        }
        if(b==null){ // carátula generada al tamaño que se ve (56x72dp), no 300x380
            b=Bitmap.createBitmap(168,216,Bitmap.Config.ARGB_8888);
            Canvas cv=new Canvas(b);
            cv.drawColor(isSnes(f)?Color.rgb(90,70,180):Color.rgb(190,40,40));
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); p.setColor(Color.WHITE);
            p.setTextSize(36); p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextAlign(Paint.Align.CENTER);
            cv.drawText(system(f),84,62,p); p.setTextSize(24);
            String t=base(f); if(t.length()>14)t=t.substring(0,14)+"…";
            cv.drawText(t,84,125,p); p.setTextSize(40); cv.drawText("🍊",84,182,p);
        }
        coverCache.put(key,b); return b;
    }
    void play(File f){
        Intent i=new Intent(this,EmulatorActivity.class);
        i.putExtra("rom",f.getAbsolutePath()); i.putExtra("snes",isSnes(f));
        startActivity(i);
    }
    void gameMenu(File f){
        boolean fav=prefs.getBoolean("fav_"+f.getName(),false);
        new AlertDialog.Builder(this).setTitle(base(f))
            .setItems(new String[]{"▶ Jugar",fav?"Quitar favorito":"★ Favorito","🖼 Poner carátula",
                "🌐 Carátula online (solo si la pides)","🩹 Aplicar parche IPS/UPS/BPS",
                "📝 Notas y guía offline","📌 Acceso directo en inicio",
                "Exportar .sav","Borrar juego (conserva estados)","Créditos y licencias"},(d,w)->{
                if(w==0)play(f);
                else if(w==1){prefs.edit().putBoolean("fav_"+f.getName(),!fav).apply();
                    if(!fav)Extras.unlock(this,"fav");refresh();}
                else if(w==2){coverTarget=f;pick(REQ_COVER,false);}
                else if(w==3)Extras.onlineCover(this,f,this::refresh);
                else if(w==4){coverTarget=f;pick(REQ_PATCH,false);}
                else if(w==5)Extras.notes(this,f);
                else if(w==6)Extras.shortcut(this,f,cover(f));
                else if(w==7)exportSav(f);
                else if(w==8)confirmDelete(f);
                else credits();
            }).show();
    }
    void settings(){
        new AlertDialog.Builder(this).setTitle("⚙ Ajustes")
            .setMessage("Orange NES+SNES v1.3.2\nCréditos: zakponeck\nvargvikernes05@gmail.com\n\n"+
            "NES: FCEUmm (libretro), GPL-2.0.\nSNES: bsnes-mercury (libretro), GPL-3.0.\n"+
            "Puente libretro propio. Licencias completas dentro del APK (assets).\n\n"+
            "APK universal: arm64-v8a, armeabi-v7a, x86_64 y x86. Android 7+.\n"+
            "Controles: en el juego, botón ☰ → Editar controles (mover, pellizcar, tamaño y opacidad).\n\n"+
            "No incluye juegos, ROMs ni BIOS. Usa solo copias de tus propios cartuchos.")
            .setPositiveButton("OK",null).show();
    }
    void credits(){
        new AlertDialog.Builder(this).setTitle("Créditos")
            .setMessage("Orange NES+SNES de zakponeck\nvargvikernes05@gmail.com\n\nNES: FCEUmm (libretro), GPL-2.0.\n"+
            "SNES: bsnes-mercury (libretro), GPL-3.0.\nPuente libretro propio.\n\n"+
            "No incluye juegos, ROMs ni BIOS. Usa solo copias de tus propios cartuchos.")
            .setPositiveButton("OK",null).show();
    }
    void confirmDelete(File f){
        new AlertDialog.Builder(this).setTitle("Borrar "+base(f)+"?")
            .setMessage("Se borra la ROM importada. Estados y .sav se conservan.")
            .setPositiveButton("Borrar",(d,w)->{f.delete();refresh();})
            .setNegativeButton("Cancelar",null).show();
    }
    void exportSav(File f){
        File sav=new File(getFilesDir(),"saves/"+base(f)+".sav");
        if(!sav.isFile()){toast("Este juego aún no tiene .sav");return;}
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/octet-stream"); i.putExtra(Intent.EXTRA_TITLE,sav.getName());
        coverTarget=sav; startActivityForResult(i,REQ_EXPORT);
    }
    void syncDialog(){
        new AlertDialog.Builder(this).setTitle("Sync y respaldo")
            .setItems(new String[]{"Exportar respaldo ZIP (saves+estados+carátulas)",
                "Importar respaldo ZIP","WebDAV: subir respaldo","WebDAV: bajar respaldo",
                "Configurar WebDAV","Sync: guardar versión local","Sync: restaurar versión local"},(d,w)->{
                if(w==0){ Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("application/zip");
                    i.putExtra(Intent.EXTRA_TITLE,"orange-nes-snes-backup.zip");
                    startActivityForResult(i,REQ_EXPORT); }
                else if(w==1)pick(REQ_IMPORT_ZIP,false);
                else if(w==2)webdav(true);
                else if(w==3)webdav(false);
                else if(w==4)webdavConfig();
                else if(w==5)localVersion(true);
                else localVersion(false);
            }).show();
    }
    void localVersion(boolean save){
        File dir=new File(getFilesDir(),"backups"); dir.mkdirs();
        if(save){
            File f=new File(dir,"backup-"+System.currentTimeMillis()+".zip");
            try(OutputStream o=new FileOutputStream(f)){writeBackup(o);
                // conservar últimas 5 versiones
                File[] fs=dir.listFiles(); Arrays.sort(fs,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
                for(int i=5;i<fs.length;i++)fs[i].delete();
                toast("Versión local guardada ✓ (últimas 5)");
            }catch(Exception e){toast("Sync falló: "+e.getMessage());}
        } else {
            File[] fs=dir.listFiles();
            if(fs==null||fs.length==0){toast("Sin versiones locales");return;}
            Arrays.sort(fs,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
            String[] names=new String[fs.length];
            for(int i=0;i<fs.length;i++)names[i]=new Date(fs[i].lastModified())+" · "+(fs[i].length()/1024)+" KB";
            new AlertDialog.Builder(this).setTitle("Restaurar versión local")
                .setItems(names,(d,w)->{
                    try(InputStream in=new FileInputStream(fs[w])){readBackup(in);toast("Restaurado ✓");refresh();}
                    catch(Exception e){toast("Error: "+e.getMessage());}
                }).show();
        }
    }
    void webdavConfig(){
        LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        EditText url=new EditText(this); url.setMinHeight(dp(52)); url.setPadding(dp(12),dp(12),dp(12),dp(12));
        url.setHint("https://servidor/remote.php/dav/files/usuario/orange.zip");
        url.setText(prefs.getString("dav_url","")); col.addView(url);
        EditText user=new EditText(this); user.setMinHeight(dp(52)); user.setPadding(dp(12),dp(12),dp(12),dp(12)); user.setHint("Usuario");
        user.setText(prefs.getString("dav_user","")); col.addView(user);
        EditText pass=new EditText(this); pass.setMinHeight(dp(52)); pass.setPadding(dp(12),dp(12),dp(12),dp(12)); pass.setHint("Contraseña (solo en tu teléfono)");
        pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD); col.addView(pass);
        new AlertDialog.Builder(this).setTitle("WebDAV").setView(col)
            .setPositiveButton("Guardar",(d,w)->prefs.edit()
                .putString("dav_url",url.getText().toString().trim())
                .putString("dav_user",user.getText().toString().trim())
                .putString("dav_pass",pass.getText().toString()).apply())
            .setNegativeButton("Cancelar",null).show();
    }
    void webdav(boolean upload){
        String url=prefs.getString("dav_url",""), user=prefs.getString("dav_user",""),
               pass=prefs.getString("dav_pass","");
        if(url.isEmpty()){toast("Configura WebDAV primero");webdavConfig();return;}
        toast(upload?"Subiendo respaldo…":"Bajando respaldo…");
        new Thread(()->{
            try{
                HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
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
                    if(!upload) readBackup(c.getInputStream());
                    runOnUiThread(()->{toast("Sync listo ✓");refresh();});
                } else runOnUiThread(()->toast("WebDAV respondió "+code));
            }catch(Exception e){ runOnUiThread(()->toast("Sync falló: "+e.getMessage())); }
        }).start();
    }
    void writeBackup(OutputStream out) throws IOException {
        try(ZipOutputStream z=new ZipOutputStream(out)){
            for(String dir:new String[]{"saves","states","covers","notes"})
                zipDir(z,new File(getFilesDir(),dir),dir);
        }
    }
    void zipDir(ZipOutputStream z,File f,String path) throws IOException {
        if(!f.exists())return;
        if(f.isDirectory()){ File[] fs=f.listFiles(); if(fs!=null)
            for(File c:fs) zipDir(z,c,path+"/"+c.getName()); return; }
        z.putNextEntry(new ZipEntry(path));
        try(InputStream in=new FileInputStream(f)){ copy(in,z); }
        z.closeEntry();
    }
    void readBackup(InputStream in) throws IOException {
        try(ZipInputStream z=new ZipInputStream(in)){
            ZipEntry e; byte[] buf=new byte[8192];
            while((e=z.getNextEntry())!=null){
                String name=new File(e.getName()).getName();
                String dir=e.getName().startsWith("states/")?"states":
                           e.getName().startsWith("covers/")?"covers":e.getName().startsWith("notes/")?"notes":"saves";
                // estados viven en subcarpeta por juego: conservar solo un nivel seguro
                String[] parts=e.getName().split("/");
                File out;
                if(dir.equals("states")&&parts.length>=3)
                    out=new File(getFilesDir(),"states/"+safe(parts[1])+"/"+safe(name));
                else out=new File(getFilesDir(),dir+"/"+safe(name));
                out.getParentFile().mkdirs();
                try(OutputStream o=new FileOutputStream(out)){
                    int n; while((n=z.read(buf))>0)o.write(buf,0,n);
                }
            }
        }
    }
    static String safe(String s){ return s.replaceAll("[^A-Za-z0-9._ -]","_"); }
    static void copy(InputStream in,OutputStream out) throws IOException {
        byte[] b=new byte[8192]; int n; while((n=in.read(b))>0)out.write(b,0,n);
    }
    void toast(String s){ Toast.makeText(this,s,Toast.LENGTH_LONG).show(); }

    @Override protected void onActivityResult(int req,int res,Intent data){
        super.onActivityResult(req,res,data);
        if(res!=RESULT_OK||data==null)return;
        try{
            if(req==REQ_SCAN){ scanTree(data.getData()); refresh(); return; }
            if(req==REQ_EXPORT){
                try(OutputStream o=getContentResolver().openOutputStream(data.getData())){
                    if(coverTarget!=null&&coverTarget.getName().endsWith(".sav")){
                        try(InputStream in=new FileInputStream(coverTarget)){copy(in,o);}
                        coverTarget=null;
                    } else writeBackup(o);
                }
                toast("Exportado ✓"); return;
            }
            List<Uri> uris=new ArrayList<>();
            if(data.getClipData()!=null)
                for(int i=0;i<data.getClipData().getItemCount();i++)
                    uris.add(data.getClipData().getItemAt(i).getUri());
            else if(data.getData()!=null) uris.add(data.getData());
            int n=0;
            for(Uri u:uris){
                if(req==REQ_COVER){ importCover(u); n++; }
                else if(req==REQ_PATCH){ applyPatchFile(u); n++; }
                else if(req==REQ_IMPORT_ZIP){
                    try(InputStream in=getContentResolver().openInputStream(u)){readBackup(in);} n++;
                } else n+=importUri(u);
            }
            toast("Importado: "+n); refresh();
        }catch(Exception e){ toast("Error: "+e.getMessage()); }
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
    int importUri(Uri u) throws IOException {
        String name=displayName(u);
        try(InputStream in=getContentResolver().openInputStream(u)){
            if(name.toLowerCase(Locale.ROOT).endsWith(".zip")){
                int n=0; ZipInputStream z=new ZipInputStream(in); ZipEntry e;
                while((e=z.getNextEntry())!=null){
                    String en=new File(e.getName()).getName();
                    if(isRom(en)){ saveRom(en,z); n++; }
                    else if(isImage(en)) saveCover(en,z);
                }
                return n;
            }
            if(isRom(name)){ saveRom(name,in); return 1; }
            if(isImage(name)){ saveCover(name,in); return 1; }
        }
        return 0;
    }
    boolean isRom(String n){ n=n.toLowerCase(Locale.ROOT);
        for(String e:EXT) if(n.endsWith(e))return true; return false; }
    boolean isImage(String n){ n=n.toLowerCase(Locale.ROOT);
        return n.endsWith(".png")||n.endsWith(".jpg")||n.endsWith(".jpeg")||n.endsWith(".webp"); }
    void saveRom(String name,InputStream in) throws IOException {
        File dir=new File(romsDir(),isSnes(new File(name))?"snes":"nes"); dir.mkdirs();
        File out=new File(dir,safe(name));
        try(OutputStream o=new FileOutputStream(out)){copy(in,o);}
    }
    void saveCover(String name,InputStream in) throws IOException {
        File dir=new File(getFilesDir(),"covers"); dir.mkdirs();
        String b=name.substring(0,name.lastIndexOf('.'));
        Bitmap bmp=BitmapFactory.decodeStream(in); if(bmp==null)return;
        try(OutputStream o=new FileOutputStream(new File(dir,safe(b)+".png"))){
            bmp.compress(Bitmap.CompressFormat.PNG,100,o);
        }
    }
    void applyPatchFile(Uri u) throws Exception {
        if(coverTarget==null)return;
        String name=displayName(u);
        byte[] rom=Extras.readAll(new FileInputStream(coverTarget));
        byte[] patch;
        try(InputStream in=getContentResolver().openInputStream(u)){patch=Extras.readAll(in);}
        byte[] out=PatchLogic.applyPatch(rom,patch,name);
        String ext=coverTarget.getName().substring(coverTarget.getName().lastIndexOf('.'));
        File dir=new File(romsDir(),isSnes(coverTarget)?"snes":"nes"); dir.mkdirs();
        File dest=new File(dir,safe(base(coverTarget)+" (parcheado)"+ext));
        try(OutputStream o=new FileOutputStream(dest)){o.write(out);}
        coverTarget=null; Extras.unlock(this,"patch");
        toast("ROM parcheada creada: "+dest.getName()+" (original intacta)");
    }
    void importCover(Uri u) throws IOException {
        if(coverTarget==null)return;
        try(InputStream in=getContentResolver().openInputStream(u)){
            Bitmap bmp=BitmapFactory.decodeStream(in); if(bmp==null)return;
            File dir=new File(getFilesDir(),"covers"); dir.mkdirs();
            try(OutputStream o=new FileOutputStream(new File(dir,base(coverTarget)+".png"))){
                bmp.compress(Bitmap.CompressFormat.PNG,100,o);
            }
        }
        coverTarget=null;
    }
    void scanTree(Uri tree){
        String docId=DocumentsContract.getTreeDocumentId(tree);
        int n=scanDoc(tree,docId,0);
        toast("Escaneo: "+n+" ROMs importadas");
    }
    int scanDoc(Uri tree,String docId,int depth){
        if(depth>6)return 0; int n=0;
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,docId);
        try(Cursor c=getContentResolver().query(children,
            new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                         DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                         DocumentsContract.Document.COLUMN_MIME_TYPE},null,null,null)){
            if(c==null)return 0;
            while(c.moveToNext()){
                String id=c.getString(0), name=c.getString(1), mime=c.getString(2);
                if(DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) n+=scanDoc(tree,id,depth+1);
                else if(name!=null&&(isRom(name)||name.toLowerCase(Locale.ROOT).endsWith(".zip")||isImage(name))){
                    Uri doc=DocumentsContract.buildDocumentUriUsingTree(tree,id);
                    try{ n+=importUri(doc); }catch(Exception ignored){}
                }
            }
        }catch(Exception ignored){}
        return n;
    }
    @Override protected void onResume(){ super.onResume(); if(list!=null)refresh(); }
}
