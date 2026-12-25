package com.zakponeck.orangenessnes;
import java.nio.ByteBuffer;
public class Native {
    static { System.loadLibrary("orange"); }
    public static native boolean loadCore(String corePath, String systemDir, String saveDir);
    public static native boolean loadGame(String romPath);
    // Bytes leidos del ZIP/ROM original sin copiar: pathForCore es la ruta
    // del marcador en biblioteca (MSU-1 busca .msu/.pcm junto a ella).
    public static native boolean loadGameBytes(String pathForCore, byte[] data);
    public static native void runFrame();
    public static native int copyFrame(ByteBuffer buffer);
    public static native int sampleRate();
    public static native double fps();
    public static native void clearAudio();
    public static native int drainAudio(short[] out);
    public static native void setButton(int id, boolean pressed);
    public static native void setButtonPort(int port, int id, boolean pressed);
    public static native void setController(int port, int device);
    public static native void setPointer(int x, int y, boolean pressed);
    public static native void setLightgun(int x, int y, boolean trigger, boolean cursor, boolean turbo, boolean pause);
    public static native byte[] getSystemRam();
    public static native void reset();
    public static native byte[] serialize();
    public static native boolean unserialize(byte[] data);
    public static native byte[] getSaveRam();
    public static native void setSaveRam(byte[] data);
    public static native boolean setCheat(int index, boolean enabled, String code);
    public static native void resetCheats();
    public static native void unload();
    public static final int B=0,Y=1,SELECT=2,START=3,UP=4,DOWN=5,LEFT=6,RIGHT=7,A=8,X=9,L=10,R=11;
}
