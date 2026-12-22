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

public class EmulatorActivity extends Activity {
    File rom; boolean snes, running, editMode, muted, smooth=true;
    double speed=1; long startedAt;
    GameView view; FrameLayout root; SharedPreferences prefs;
    final Map<String,Button> pad=new LinkedHashMap<>();
    final Deque<byte[]> rewind=new ArrayDeque<>();
    int frameCount; AudioTrack audio; Thread gameThread;
    static final Object LOCK=new Object();

    static class Def{String name;int id;float x,y,s;
        Def(String n,int i,float x,float y,float s){name=n;id=i;this.x=x;this.y=y;this.s=s;}}
    List<Def> defs(){
        List<Def> d=new ArrayList<>(Arrays.asList(
            new Def("◀",Native.LEFT,.06f,.72f,.13f), new Def("▶",Native.RIGHT,.24f,.72f,.13f),
            new Def("▲",Native.UP,.15f,.58f,.13f), new Def("▼",Native.DOWN,.15f,.86f,.13f),
            new Def("B",Native.B,.72f,.80f,.15f), new Def("A",Native.A,.88f,.68f,.15f),
            new Def("SELECT",Native.SELECT,.38f,.92f,.16f), new Def("START",Native.START,.56f,.92f,.16f),
            new Def("☰",-1,.94f,.06f,.11f), new Def("↶",-2,.06f,.06f,.11f)));
        if(snes){ d.add(new Def("Y",Native.Y,.60f,.68f,.15f));
                  d.add(new Def("X",Native.X,.76f,.54f,.15f));
                  d.add(new Def("L",Native.L,.08f,.34f,.16f));
                  d.add(new Def("R",Native.R,.88f,.34f,.16f)); }
        return d;
    }
    String key(){ return (snes?"snes_":"nes_")+(getResources().getConfiguration().orientation); }

    @Override protected void onCreate(Bundle b){
        super.onCreate(b); prefs=getSharedPreferences("orange",MODE_PRIVATE);
        rom=new File(getIntent().getStringExtra("rom")); snes=getIntent().getBooleanExtra("snes",false);
        root=new FrameLayout(this); root.setBackgroundColor(Color.BLACK);
        view=new GameView(this); root.addView(view,new FrameLayout.LayoutParams(-1,-1));
        setContentView(root);
        buildPad();
        if(!loadCore()){ toast("No se pudo cargar el núcleo"); finish(); return; }
        startedAt=System.currentTimeMillis(); running=true;
        startAudio(); startGame();
    }
    boolean loadCore(){
        File sys=new File(getFilesDir(),"system"); sys.mkdirs();
        File save=new File(getFilesDir(),"saves"); save.mkdirs();
        String lib=getApplicationInfo().nativeLibraryDir+(snes?"/libbsnes.so":"/libfceumm.so");
        synchronized(LOCK){
            if(!Native.loadCore(lib,sys.getAbsolutePath(),save.getAbsolutePath()))return false;
            if(!Native.loadGame(rom.getAbsolutePath()))return false;
            File sav=new File(save,MainActivity.base(rom)+".sav");
            if(sav.isFile()) try{ Native.setSaveRam(readAll(sav)); }catch(Exception ignored){}
            applyCheats();
        }
        return true;
    }
    void buildPad(){
        for(Button old:pad.values()) root.removeView(old); pad.clear();
        float global=prefs.getFloat("pad_size",1f), alpha=prefs.getFloat("pad_alpha",.75f);
        for(Def d:defs()){
            Button btn=new Button(this); btn.setText(d.name); btn.setAllCaps(false);
            btn.setTextColor(Color.WHITE); btn.setAlpha(alpha);
            btn.setBackgroundColor(Color.argb(110,255,110,0));
            float x=prefs.getFloat(key()+"_x_"+d.name,d.x), y=prefs.getFloat(key()+"_y_"+d.name,d.y);
            float s=prefs.getFloat(key()+"_s_"+d.name,d.s)*global;
            btn.setTag(new float[]{x,y,s,d.id});
            btn.setOnTouchListener((v,ev)->padTouch(d,btn,ev));
            pad.put(d.name,btn); root.addView(btn);
        }
        root.post(this::layoutPad);
    }
    void layoutPad(){
        int W=root.getWidth(),H=root.getHeight(); if(W==0)return;
        for(Button btn:pad.values()){
            float[] t=(float[])btn.getTag();
            int size=Math.max(96,(int)(Math.min(W,H)*t[2]*1.6f));
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(size,size);
            lp.leftMargin=clamp((int)(t[0]*W-size/2),0,Math.max(0,W-size));
            lp.topMargin=clamp((int)(t[1]*H-size/2),0,Math.max(0,H-size));
            btn.setLayoutParams(lp);
        }
    }
    static int clamp(int v,int a,int b){return Math.max(a,Math.min(b,v));}
    float lastX,lastY,lastDist;
    boolean padTouch(Def d,Button btn,MotionEvent ev){
        float[] t=(float[])btn.getTag();
        if(editMode){
            if(ev.getPointerCount()==2){
                float dist=(float)Math.hypot(ev.getX(0)-ev.getX(1),ev.getY(0)-ev.getY(1));
                if(ev.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN)lastDist=dist;
                else if(lastDist>0){ t[2]=Math.max(.06f,Math.min(.30f,t[2]*dist/lastDist)); lastDist=dist;
                    savePad(d,t); layoutPad(); }
                return true;
            }
            if(ev.getAction()==MotionEvent.ACTION_DOWN){lastX=ev.getRawX();lastY=ev.getRawY();}
            else if(ev.getAction()==MotionEvent.ACTION_MOVE){
                t[0]+= (ev.getRawX()-lastX)/Math.max(1,root.getWidth());
                t[1]+= (ev.getRawY()-lastY)/Math.max(1,root.getHeight());
                t[0]=Math.max(0,Math.min(1,t[0])); t[1]=Math.max(0,Math.min(1,t[1]));
                lastX=ev.getRawX(); lastY=ev.getRawY(); savePad(d,t); layoutPad();
            }
            return true;
        }
        if(d.id==-1){ if(ev.getAction()==MotionEvent.ACTION_DOWN)menu(); return true; }
        if(d.id==-2){ if(ev.getAction()==MotionEvent.ACTION_DOWN)doRewind(); return true; }
        if(ev.getAction()==MotionEvent.ACTION_DOWN){Native.setButton(d.id,true);vibrate();}
        else if(ev.getAction()==MotionEvent.ACTION_UP||ev.getAction()==MotionEvent.ACTION_CANCEL)
            Native.setButton(d.id,false);
        return true;
    }
    void savePad(Def d,float[] t){ prefs.edit()
        .putFloat(key()+"_x_"+d.name,t[0]).putFloat(key()+"_y_"+d.name,t[1])
        .putFloat(key()+"_s_"+d.name,t[2]).apply(); }
    void vibrate(){ Vibrator v=(Vibrator)getSystemService(VIBRATOR_SERVICE);
        if(v!=null)v.vibrate(VibrationEffect.createOneShot(15,VibrationEffect.DEFAULT_AMPLITUDE)); }

    void startGame(){
        gameThread=new Thread(()->{
            long next=System.nanoTime();
            while(running){
                synchronized(LOCK){
                    Native.runFrame();
                    if(speed>=2)Native.runFrame();
                    if(speed>=4){Native.runFrame();Native.runFrame();}
                    frameCount++;
                    if(frameCount%120==0){
                        byte[] s=Native.serialize();
                        if(s!=null){ rewind.addLast(s); while(rewind.size()>15)rewind.removeFirst(); }
                    }
                }
                view.postInvalidate();
                next+= (long)(16_666_667/Math.min(speed,1));
                long sleep=(next-System.nanoTime())/1_000_000;
                if(sleep>0) try{Thread.sleep(sleep);}catch(Exception ignored){}
                else next=System.nanoTime();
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
        new Thread(()->{ short[] buf=new short[4096];
            while(running){ int n=Native.drainAudio(buf);
                if(n>0&&!muted)audio.write(buf,0,n);
                else try{Thread.sleep(8);}catch(Exception ignored){} }
        }).start();
    }
    class GameView extends View{
        final ByteBuffer buf=ByteBuffer.allocateDirect(512*512*2).order(ByteOrder.nativeOrder());
        Bitmap bmp; int bw,bh;
        GameView(Context c){super(c);}
        @Override protected void onDraw(Canvas cv){
            cv.drawColor(Color.BLACK);
            int wh; synchronized(LOCK){ buf.rewind(); wh=Native.copyFrame(buf); }
            int w=wh&0xffff,h=(wh>>16)&0xffff; if(w==0||h==0)return;
            if(bmp==null||bw!=w||bh!=h){bmp=Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565);bw=w;bh=h;}
            buf.rewind(); buf.limit(w*h*2); bmp.copyPixelsFromBuffer(buf);
            float scale=Math.min((float)getWidth()/w,(float)getHeight()/h);
            float dw=w*scale,dh=h*scale,x=(getWidth()-dw)/2,y=(getHeight()-dh)/2;
            Paint p=new Paint(); p.setFilterBitmap(smooth);
            cv.drawBitmap(bmp,null,new RectF(x,y,x+dw,y+dh),p);
        }
    }
    void menu(){
        String[] items={"💾 Guardar estado","📂 Cargar estado","↶ Rewind (30 s)","🎮 Editar controles",
            "🧩 Cheats","⏩ Velocidad: "+speed+"x",muted?"🔊 Activar sonido":"🔇 Silenciar",
            smooth?"Filtro: suave":"Filtro: píxel","📷 Captura","🔄 Reiniciar","Salir"};
        new AlertDialog.Builder(this).setTitle(MainActivity.base(rom)+" · "+(snes?"SNES":"NES"))
            .setItems(items,(d,w)->{
                if(w==0)slots(true); else if(w==1)slots(false); else if(w==2)doRewind();
                else if(w==3)editControls(); else if(w==4)cheats();
                else if(w==5){speed=speed>=4?.5:speed*2;toast("Velocidad "+speed+"x");}
                else if(w==6)muted=!muted; else if(w==7)smooth=!smooth;
                else if(w==8)screenshot();
                else if(w==9)synchronized(LOCK){Native.reset();}
                else finish();
            }).show();
    }
    File stateDir(){File f=new File(getFilesDir(),"states/"+MainActivity.base(rom));f.mkdirs();return f;}
    void slots(boolean save){
        String[] names=new String[10];
        for(int i=0;i<10;i++){File f=new File(stateDir(),(i+1)+".state");
            names[i]="Slot "+(i+1)+(f.isFile()?" · "+new Date(f.lastModified()):" · vacío");}
        new AlertDialog.Builder(this).setTitle(save?"Guardar estado":"Cargar estado")
            .setItems(names,(d,w)->{
                File f=new File(stateDir(),(w+1)+".state");
                try{
                    if(save){ byte[] s; synchronized(LOCK){s=Native.serialize();}
                        if(s==null){toast("El núcleo no pudo guardar");return;}
                        writeAll(f,s); saveThumb(w+1); toast("Guardado slot "+(w+1)); }
                    else if(f.isFile()){ synchronized(LOCK){Native.unserialize(readAll(f));}
                        toast("Cargado slot "+(w+1)); }
                    else toast("Slot vacío");
                }catch(Exception e){toast("Error: "+e.getMessage());}
            }).show();
    }
    void saveThumb(int slot){
        try{ if(view.bmp!=null) try(OutputStream o=new FileOutputStream(
            new File(stateDir(),slot+".png"))){view.bmp.compress(Bitmap.CompressFormat.PNG,100,o);} }
        catch(Exception ignored){}
    }
    void doRewind(){
        byte[] s=rewind.pollLast();
        if(s==null){toast("Rewind aún sin datos");return;}
        synchronized(LOCK){Native.unserialize(s);} toast("↶ Rewind");
    }
    void editControls(){
        editMode=true; toast("Arrastra botones · pellizca para tamaño · ☰ para terminar");
        LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        TextView t=new TextView(this); t.setText("Tamaño general"); col.addView(t);
        SeekBar size=new SeekBar(this); size.setMax(100);
        size.setProgress((int)(prefs.getFloat("pad_size",1)*50)); col.addView(size);
        TextView t2=new TextView(this); t2.setText("Opacidad"); col.addView(t2);
        SeekBar alpha=new SeekBar(this); alpha.setMax(100);
        alpha.setProgress((int)(prefs.getFloat("pad_alpha",.75f)*100)); col.addView(alpha);
        new AlertDialog.Builder(this).setTitle("Editar controles").setView(col)
            .setPositiveButton("Listo",(d,w)->{editMode=false;
                prefs.edit().putFloat("pad_size",Math.max(.5f,size.getProgress()/50f))
                    .putFloat("pad_alpha",Math.max(.2f,alpha.getProgress()/100f)).apply();
                buildPad();})
            .setNeutralButton("Restablecer",(d,w)->{editMode=false;
                SharedPreferences.Editor e=prefs.edit();
                for(String k:new ArrayList<>(prefs.getAll().keySet()))
                    if(k.startsWith(key()+"_"))e.remove(k);
                e.apply(); buildPad();})
            .setOnCancelListener(d->editMode=false).show();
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
        new AlertDialog.Builder(this).setTitle(snes?"Cheats SNES (Game Genie / Pro Action Replay)":"Cheats NES (Game Genie)")
            .setItems(names,(d,w)->{
                if(w==list.size()){
                    EditText e=new EditText(this); e.setHint("Nombre:: CÓDIGO");
                    new AlertDialog.Builder(this).setTitle("Nuevo cheat").setView(e)
                        .setPositiveButton("Agregar",(dd,ww)->{
                            String v=e.getText().toString().trim();
                            if(!v.contains("::"))v="Cheat:: "+v;
                            list.add(v); saveCheats(list); cheats(); })
                        .setNegativeButton("Cancelar",null).show();
                } else {
                    String c=list.get(w);
                    list.set(w,c.startsWith("!")?c.substring(1):"!"+c);
                    saveCheats(list); cheats();
                }
            }).show();
    }
    void saveCheats(List<String> list){
        prefs.edit().putString("cheats_"+rom.getName(),String.join("\n",list)).apply();
        synchronized(LOCK){applyCheats();}
    }
    void screenshot(){
        try{
            File dir=new File(getExternalFilesDir(null),"capturas"); dir.mkdirs();
            File f=new File(dir,MainActivity.base(rom)+"-"+System.currentTimeMillis()+".png");
            try(OutputStream o=new FileOutputStream(f)){
                view.bmp.compress(Bitmap.CompressFormat.PNG,100,o); }
            toast("Captura: "+f.getAbsolutePath());
        }catch(Exception e){toast("Captura falló");}
    }
    static byte[] readAll(File f) throws IOException {
        try(InputStream in=new FileInputStream(f)){
            ByteArrayOutputStream b=new ByteArrayOutputStream(); byte[] buf=new byte[8192]; int n;
            while((n=in.read(buf))>0)b.write(buf,0,n); return b.toByteArray(); }
    }
    static void writeAll(File f,byte[] data) throws IOException {
        f.getParentFile().mkdirs();
        try(OutputStream o=new FileOutputStream(f)){o.write(data);}
    }
    void saveRam(){
        try{ byte[] s; synchronized(LOCK){s=Native.getSaveRam();}
            if(s!=null&&s.length>0)writeAll(new File(getFilesDir(),
                "saves/"+MainActivity.base(rom)+".sav"),s);
        }catch(Exception ignored){}
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    @Override public boolean onKeyDown(int code,KeyEvent ev){
        Integer id=keyMap(code);
        if(id!=null){Native.setButton(id,true);return true;}
        return super.onKeyDown(code,ev);
    }
    @Override public boolean onKeyUp(int code,KeyEvent ev){
        Integer id=keyMap(code);
        if(id!=null){Native.setButton(id,false);return true;}
        return super.onKeyUp(code,ev);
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
    @Override protected void onPause(){
        super.onPause(); saveRam();
        long t=prefs.getLong("time_"+rom.getName(),0)+(System.currentTimeMillis()-startedAt);
        prefs.edit().putLong("time_"+rom.getName(),t).apply(); startedAt=System.currentTimeMillis();
    }
    @Override protected void onDestroy(){
        running=false; saveRam();
        synchronized(LOCK){Native.unload();}
        if(audio!=null){audio.stop();audio.release();}
        super.onDestroy();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration c){
        super.onConfigurationChanged(c); buildPad();
    }
}
