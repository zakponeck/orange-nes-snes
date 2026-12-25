package com.zakponeck.orangenessnes;
import java.io.*;
import java.nio.file.*;
import java.util.zip.*;
public class RomRefTest {
    static void check(boolean ok,String msg){ if(!ok)throw new AssertionError(msg); }
    public static void main(String[] a)throws Exception{
        RomRef r=new RomRef("zip","content://x/Juegos%20NES.zip","carpeta/Juego (USA).nes",12345,999);
        RomRef q=RomRef.parse(r.encode());
        check(q!=null&&q.kind.equals("zip")&&q.entry.endsWith("Juego (USA).nes")
            &&q.size==12345&&q.crc==999,"roundtrip ref");
        check(RomRef.parse("NES fake rom")==null,"rom real no es ref");
        File tmp=File.createTempFile("orange-zip",".zip");
        try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(tmp))){
            z.putNextEntry(new ZipEntry("a/Juego.nes")); z.write(new byte[]{1,2,3,4}); z.closeEntry();
            z.putNextEntry(new ZipEntry("b/Otro.sfc")); z.write(new byte[100]); z.closeEntry();
        }
        try(RandomAccessFile raf=new RandomAccessFile(tmp,"r")){
            java.util.List<ZipIndex.Entry> es=ZipIndex.read(raf.getChannel());
            check(es.size()==2&&es.get(0).size==4&&es.get(1).size==100,"zip index");
            check(es.get(0).crc!=0,"crc presente");
        }
        tmp.delete();
        System.out.println("RomRefTest OK");
    }
}
