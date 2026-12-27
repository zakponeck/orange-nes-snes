package com.zakponeck.orangenessnes;

import android.app.*;
import android.content.*;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Extras v1.3: estadísticas, logros, notas/guías, carátula online opcional,
 *  parches, acceso directo y RetroAchievements (perfil). Código propio. */
final class Extras {
    private Extras(){}
    // EmulatorActivity lo conecta para pausar el juego con diálogos de Extras
    static java.util.function.Consumer<Boolean> dialogHook;
    static AlertDialog openDlg;
    static AlertDialog showDlg(AlertDialog.Builder b){
        // Un solo diálogo de Extras a la vez: el nuevo reemplaza al anterior.
        if(openDlg!=null&&openDlg.isShowing())openDlg.dismiss();
        if(dialogHook!=null)dialogHook.accept(true);
        AlertDialog d=b.create(); openDlg=d;
        d.setOnDismissListener(x->{ if(openDlg==d)openDlg=null;
            if(dialogHook!=null)dialogHook.accept(false); });
        d.show(); return d;
    }
    static final String[][] ACH={
        {"first","🎮 Primera partida","Juega cualquier juego"},
        {"ten","⏱ 10 minutos","Juega 10 minutos en total"},
        {"hour","🏆 1 hora","Juega 1 hora en total"},
        {"state","💾 Primer estado","Guarda un estado"},
        {"shot","📷 Fotógrafo","Haz una captura o MP4"},
        {"cheat","🧩 Tramposo","Activa un cheat"},
        {"multi","👥 Multijugador","Juega por WiFi con otra persona"},
        {"patch","🩹 Parcheado","Crea una ROM parcheada IPS/UPS/BPS"},
        {"fav","★ Favorito","Marca un favorito"},
        {"streak3","🔥 Racha 3 días","Juega 3 días distintos"},
        {"peripheral","🎯 Periférico","Usa multitap/Four Score, Zapper o Super Scope"},
        {"pack","💿 Pack","Importa MSU-1 o un HD pack"},
    };
    static void unlock(Activity a,String id){
        SharedPreferences p=a.getSharedPreferences("orange",Context.MODE_PRIVATE);
        if(p.getBoolean("ach_"+id,false))return;
        p.edit().putBoolean("ach_"+id,true).apply();
        for(String[] x:ACH) if(x[0].equals(id)){
            // unlock puede venir del escaneo en hilo fondo: Toast exige Looper
            if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())
                Toast.makeText(a,"Logro: "+x[1],Toast.LENGTH_LONG).show();
            else a.runOnUiThread(()->
                Toast.makeText(a,"Logro: "+x[1],Toast.LENGTH_LONG).show());
        }
    }
    static void notePlayDay(Activity a){
        SharedPreferences p=a.getSharedPreferences("orange",Context.MODE_PRIVATE);
        String day=new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.ROOT).format(new Date());
        Set<String> days=new HashSet<>(p.getStringSet("play_days",new HashSet<>()));
        days.add(day); p.edit().putStringSet("play_days",days).apply();
        if(days.size()>=3)unlock(a,"streak3");
    }
    static String statsText(Activity a,List<File> games){
        SharedPreferences p=a.getSharedPreferences("orange",Context.MODE_PRIVATE);
        long total=0; int sessions=0; List<String[]> top=new ArrayList<>();
        int refs=0,copies=0; long internal=0,referenced=0;
        for(File f:games){
            if(RomRef.isRef(f)){refs++;referenced+=Math.max(0,RomRef.displaySize(f));}
            else{copies++;internal+=f.length();}
            long t=p.getLong("time_"+f.getName(),0); total+=t;
            sessions+=p.getInt("sessions_"+f.getName(),0);
            if(t>0)top.add(new String[]{MainActivity.base(f),String.valueOf(t/60000)});
        }
        Collections.sort(top,(x,y)->Long.compare(Long.parseLong(y[1]),Long.parseLong(x[1])));
        StringBuilder s=new StringBuilder();
        s.append("Juegos: ").append(games.size())
         .append("\nSesiones: ").append(sessions)
         .append("\nTiempo total: ").append(total/60000).append(" min")
         .append("\nDías jugados: ").append(p.getStringSet("play_days",new HashSet<>()).size())
         .append("\n🔗 Sin duplicar: ").append(refs).append(" juego(s) en tus archivos originales")
         .append("\n💾 Copias internas antiguas: ").append(copies).append(" · ")
         .append(MainActivity.formatBytes(internal)).append(" en datos de la app")
         .append("\n\nTop 5:\n");
        for(int i=0;i<Math.min(5,top.size());i++)
            s.append(i+1).append(". ").append(top.get(i)[0]).append(" — ").append(top.get(i)[1]).append(" min\n");
        if(top.isEmpty())s.append("Aún sin partidas registradas.\n");
        return s.toString();
    }
    static void showStats(Activity a,List<File> games){
        showDlg(new AlertDialog.Builder(a).setTitle("📊 Estadísticas")
            .setMessage(statsText(a,games)).setPositiveButton("OK",null));
    }
    static void showAchievements(Activity a){
        SharedPreferences p=a.getSharedPreferences("orange",Context.MODE_PRIVATE);
        StringBuilder s=new StringBuilder(); int got=0;
        for(String[] x:ACH){ boolean g=p.getBoolean("ach_"+x[0],false); if(g)got++;
            s.append(g?"✅ ":"⬜ ").append(x[1]).append(" — ").append(x[2]).append("\n"); }
        s.insert(0,"Logros locales: "+got+"/"+ACH.length+"\n\n");
        String ra=p.getString("ra_summary","");
        if(!ra.isEmpty())s.append("\nRetroAchievements: ").append(ra);
        showDlg(new AlertDialog.Builder(a).setTitle("🏅 Logros").setMessage(s.toString())
            .setPositiveButton("OK",null)
            .setNeutralButton("RetroAchievements…",(d,w)->raConfig(a)));
    }
    static void styleField(Activity a,EditText e){
        int dp=Math.round(a.getResources().getDisplayMetrics().density);
        e.setMinHeight(52*dp); e.setPadding(14*dp,12*dp,14*dp,12*dp);
        e.setTextColor(Color.WHITE); e.setHintTextColor(Color.rgb(140,134,165));
        e.setTextSize(15); e.setSingleLine(true);
        GradientDrawable g=new GradientDrawable(); g.setColor(Color.rgb(35,32,46));
        g.setCornerRadius(14*dp); g.setStroke(dp,Color.rgb(58,54,77));
        e.setBackground(g);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(0,4*dp,0,4*dp); e.setLayoutParams(lp);
    }
    static void raConfig(Activity a){
        SharedPreferences p=a.getSharedPreferences("orange",Context.MODE_PRIVATE);
        LinearLayout col=new LinearLayout(a); col.setOrientation(LinearLayout.VERTICAL);
        int dp52=Math.round(52*a.getResources().getDisplayMetrics().density);
        int dp=Math.round(a.getResources().getDisplayMetrics().density);
        col.setPadding(20*dp,8*dp,20*dp,4*dp);
        EditText user=new EditText(a); user.setHint("Usuario RetroAchievements");
        styleField(a,user); user.setText(p.getString("ra_user","")); col.addView(user);
        EditText key=new EditText(a); key.setHint("API key (solo en tu teléfono)");
        styleField(a,key); key.setInputType(129); col.addView(key);
        CheckBox hardcore=new CheckBox(a); hardcore.setText("Modo hardcore (preferencia)");
        hardcore.setMinHeight(dp52); hardcore.setChecked(p.getBoolean("ra_hardcore",false));
        col.addView(hardcore);
        showDlg(new AlertDialog.Builder(a).setTitle("RetroAchievements (perfil)").setView(col)
            .setMessage("Consulta puntos y logros recientes. El desbloqueo dentro del juego no está en estos núcleos libretro.")
            .setPositiveButton("Consultar",(d,w)->{
                String u=user.getText().toString().trim(), k=key.getText().toString().trim();
                if(u.isEmpty())u=p.getString("ra_user","");
                if(k.isEmpty())k=p.getString("ra_key",""); // no borrar la guardada
                final String fu=u, fk=k;
                p.edit().putString("ra_user",u).putString("ra_key",k).putBoolean("ra_hardcore",hardcore.isChecked()).apply();
                new Thread(()->{
                    try{
                        String url="https://retroachievements.org/API/API_GetUserSummary.php?z="+
                            URLEncoder.encode(fu,"UTF-8")+"&y="+URLEncoder.encode(fk,"UTF-8")+
                            "&u="+URLEncoder.encode(fu,"UTF-8")+"&g=5&a=5";
                        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
                        c.setConnectTimeout(10000); c.setReadTimeout(10000);
                        if(c.getResponseCode()!=200)
                            throw new IOException("servidor respondió "+c.getResponseCode());
                        String body=new String(readAll(c.getInputStream()),StandardCharsets.UTF_8);
                        String pts=field(body,"TotalPoints"), soft=field(body,"TotalSoftcorePoints");
                        if(pts.equals("?")||soft.equals("?"))
                            throw new IOException("usuario o API key no válidos");
                        String sum=fu+": "+pts+" puntos hardcore, "+soft+" softcore";
                        p.edit().putString("ra_summary",sum).apply();
                        a.runOnUiThread(()->{ if(a.isFinishing()||a.isDestroyed())return;
                            Toast.makeText(a,sum,Toast.LENGTH_LONG).show();showAchievements(a);});
                    }catch(Exception e){ a.runOnUiThread(()->{
                        if(!a.isFinishing()&&!a.isDestroyed())
                        Toast.makeText(a,"RetroAchievements falló: "+e.getMessage(),Toast.LENGTH_LONG).show(); }); }
                }).start();
            }).setNegativeButton("Cancelar",null));
    }
    static void raPanel(Activity a,File rom){
        SharedPreferences p=a.getSharedPreferences("orange",Context.MODE_PRIVATE);
        String user=p.getString("ra_user",""), sum=p.getString("ra_summary","");
        boolean hardcore=p.getBoolean("ra_hardcore",false);
        String msg=(user.isEmpty()?"Sin cuenta vinculada todavía.":"Cuenta: "+user)
            +(sum.isEmpty()?"":"\n"+sum)
            +"\nModo hardcore: "+(hardcore?"activado":"desactivado")
            +"\n\nJuego: "+MainActivity.base(rom)+" ("+MainActivity.system(rom)+")"
            +"\n\nHonesto: estos núcleos libretro no integran rcheevos, así que Orange "
            +"consulta tu perfil/puntos y guarda tu preferencia hardcore, pero no "
            +"desbloquea logros en el servidor de RetroAchievements dentro del juego.";
        showDlg(new AlertDialog.Builder(a).setTitle("🏅 RetroAchievements").setMessage(msg)
            .setPositiveButton(user.isEmpty()?"Vincular cuenta":"Consultar perfil",(d,w)->raConfig(a))
            .setNeutralButton(hardcore?"Quitar hardcore":"Activar hardcore",(d,w)->{
                p.edit().putBoolean("ra_hardcore",!hardcore).apply(); raPanel(a,rom); })
            .setNegativeButton("Cerrar",null));
    }
    static String field(String json,String name){
        int i=json.indexOf("\""+name+"\""); if(i<0)return "?";
        int c=json.indexOf(':',i); if(c<0)return "?";
        int j=c+1; while(j<json.length()&&" \"".indexOf(json.charAt(j))>=0)j++;
        int k=j; while(k<json.length()&&Character.isDigit(json.charAt(k)))k++;
        return k>j?json.substring(j,k):"?";
    }
    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream(); byte[] buf=new byte[8192]; int n;
        while((n=in.read(buf))>0)b.write(buf,0,n); return b.toByteArray();
    }
    static File notesFile(Activity a,File rom){
        File d=new File(a.getFilesDir(),"notes"); d.mkdirs();
        return new File(d,MainActivity.base(rom)+".txt");
    }
    static void notes(Activity a,File rom){
        File f=notesFile(a,rom); String cur="";
        try{ if(f.isFile())cur=new String(readAll(new FileInputStream(f)),StandardCharsets.UTF_8); }
        catch(Exception ignored){}
        EditText e=new EditText(a); styleField(a,e); e.setSingleLine(false);
        e.setHint("Notas y guía offline. Checklist: [ ] pendiente, [x] hecho");
        e.setText(cur); e.setMinLines(8); e.setGravity(android.view.Gravity.TOP);
        showDlg(new AlertDialog.Builder(a).setTitle("📝 "+MainActivity.base(rom)).setView(e)
            .setPositiveButton("Guardar",(d,w)->{
                try{ EmulatorActivity.writeAll(f,
                        e.getText().toString().getBytes(StandardCharsets.UTF_8));
                    Toast.makeText(a,"Notas guardadas ✓",Toast.LENGTH_SHORT).show();
                }catch(Exception ex){Toast.makeText(a,"Error: "+ex.getMessage(),Toast.LENGTH_LONG).show();}
            }).setNegativeButton("Cancelar",null));
    }
    /** Carátula online SOLO si Brandon la pide (offline por defecto). */
    static void onlineCover(Activity a,File rom,Runnable done){
        showDlg(new AlertDialog.Builder(a).setTitle("🖼 Carátula online")
            .setMessage("Se buscará en thumbnails.libretro.com con el nombre exacto del juego. "+
                "Solo esta vez; la app no descarga nada automáticamente.")
            .setPositiveButton("Buscar",(d,w)->new Thread(()->{
                try{
                    String sys=MainActivity.isSnes(rom)?
                        "Nintendo - Super Nintendo Entertainment System":
                        "Nintendo - Nintendo Entertainment System";
                    String name=MainActivity.base(rom).replaceAll("[&*/:`<>?\\\\|]","_");
                    String url="https://thumbnails.libretro.com/"+
                        URLEncoder.encode(sys,"UTF-8").replace("+","%20")+
                        "/Named_Boxarts/"+URLEncoder.encode(name,"UTF-8").replace("+","%20")+".png";
                    HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
                    c.setConnectTimeout(10000); c.setReadTimeout(15000);
                    if(c.getResponseCode()!=200)throw new IOException("no encontrada ("+c.getResponseCode()+")");
                    Bitmap bmp=BitmapFactory.decodeStream(c.getInputStream());
                    if(bmp==null)throw new IOException("imagen inválida");
                    File dir=new File(a.getFilesDir(),"covers"); dir.mkdirs();
                    File tmp=new File(dir,MainActivity.base(rom)+".png.tmp");
                    boolean okc;
                    try(OutputStream o=new FileOutputStream(tmp)){
                        okc=bmp.compress(Bitmap.CompressFormat.PNG,100,o);
                    }
                    File dest=new File(dir,MainActivity.base(rom)+".png");
                    if(!okc||tmp.length()==0||!tmp.renameTo(dest)){
                        tmp.delete(); throw new IOException("no se pudo guardar la carátula"); }
                    a.runOnUiThread(()->{ if(a.isFinishing()||a.isDestroyed())return;
                        Toast.makeText(a,"Carátula descargada ✓",Toast.LENGTH_SHORT).show();done.run();});
                }catch(Exception e){ a.runOnUiThread(()->{
                    if(!a.isFinishing()&&!a.isDestroyed())
                    Toast.makeText(a,"Carátula: "+e.getMessage()+" (revisa el nombre exacto)",Toast.LENGTH_LONG).show(); }); }
            }).start()).setNegativeButton("Cancelar",null));
    }
    static void shortcut(Activity a,File rom,Bitmap cover){
        try{
            Intent i=new Intent(a,MainActivity.class);
            i.setAction(Intent.ACTION_VIEW);
            i.putExtra("play",rom.getAbsolutePath());
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
            if(Build.VERSION.SDK_INT>=26){
                ShortcutManager sm=a.getSystemService(ShortcutManager.class);
                if(sm!=null&&sm.isRequestPinShortcutSupported()){
                    ShortcutInfo info=new ShortcutInfo.Builder(a,"game_"+rom.getName())
                        .setShortLabel(MainActivity.base(rom))
                        .setLongLabel("Jugar "+MainActivity.base(rom))
                        .setIcon(Icon.createWithBitmap(cover)).setIntent(i).build();
                    boolean sent=sm.requestPinShortcut(info,null);
                    Toast.makeText(a,sent?"Acceso directo solicitado: confírmalo en el inicio"
                        :"El lanzador no aceptó el acceso directo",Toast.LENGTH_LONG).show();
                    return;
                }
            }
            Intent install=new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
            install.putExtra(Intent.EXTRA_SHORTCUT_NAME,MainActivity.base(rom));
            install.putExtra(Intent.EXTRA_SHORTCUT_INTENT,i);
            install.putExtra(Intent.EXTRA_SHORTCUT_ICON,cover);
            a.sendBroadcast(install);
            Toast.makeText(a,"Acceso directo creado",Toast.LENGTH_SHORT).show();
        }catch(Exception e){ Toast.makeText(a,"Acceso directo falló: "+e.getMessage(),Toast.LENGTH_LONG).show(); }
    }
}
