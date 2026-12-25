package com.zakponeck.orangenessnes;
public class PresentationTest {
    static void check(boolean ok,String msg){ if(!ok)throw new AssertionError(msg); }
    public static void main(String[] a){
        // Cuatro modos, por defecto 720p suave, valores fuera de rango seguros
        check(Presentation.NAMES.length==4&&Presentation.LABELS.length==4
            &&Presentation.HEIGHTS.length==4,"cuatro modos");
        check(Presentation.DEFAULT==2
            &&Presentation.targetHeight(Presentation.DEFAULT)==720,"defecto 720p");
        check(Presentation.clamp(-5)==0&&Presentation.clamp(99)==3,"clamp");
        check(Presentation.targetHeight(0)==0&&Presentation.targetHeight(1)==480
            &&Presentation.targetHeight(3)==1080,"altos destino");

        // Intermedio proporcional sin deformar: NES 256x240 y SNES 256x224
        long nes720=Presentation.scaledSize(256,240,2);
        check(Presentation.heightOf(nes720)==720
            &&Presentation.widthOf(nes720)==768,"NES 720p "+nes720);
        long snes1080=Presentation.scaledSize(256,224,3);
        check(Presentation.heightOf(snes1080)==1080
            &&Presentation.widthOf(snes1080)==1234,"SNES 1080p "+snes1080);
        long snes480=Presentation.scaledSize(256,224,1);
        check(Presentation.heightOf(snes480)==480
            &&Presentation.widthOf(snes480)==549,"SNES 480p "+snes480);

        // Original e inválidos: sin intermedio
        check(Presentation.scaledSize(256,240,0)==0,"original sin intermedio");
        check(Presentation.scaledSize(0,240,2)==0
            &&Presentation.scaledSize(256,0,2)==0,"inválido sin intermedio");
        // HD pack / hi-res ya mayor que el destino: no bajar y resubir
        check(Presentation.scaledSize(1024,960,1)==0,"HD pack no se degrada a 480p");
        check(Presentation.scaledSize(512,448,1)>0,"hi-res 448 sí sube a 480p");
        check(Presentation.scaledSize(512,480,1)==0,"igual al destino: directo");

        // Original píxel perfecto: escala entera en pantalla 720x1600 (C75)
        long d=Presentation.destSize(720,1600,256,240,0);
        check(Presentation.widthOf(d)==512&&Presentation.heightOf(d)==480,
            "NES original 2x en vertical "+d);
        d=Presentation.destSize(1600,720,256,224,0);
        check(Presentation.widthOf(d)==768&&Presentation.heightOf(d)==672,
            "SNES original 3x en horizontal "+d);
        // Pantalla menor que el cuadro nativo: ajusta sin salirse
        d=Presentation.destSize(200,200,256,240,0);
        check(Presentation.widthOf(d)<=200&&Presentation.heightOf(d)<=200
            &&Presentation.widthOf(d)>0,"original pantalla chica "+d);

        // Suave: llena conservando proporción (como el filtro suave anterior)
        d=Presentation.destSize(720,1600,256,240,2);
        check(Presentation.widthOf(d)==720&&Presentation.heightOf(d)==675,
            "NES 720p llena ancho "+d);
        d=Presentation.destSize(1600,720,256,224,3);
        check(Presentation.heightOf(d)==720&&Presentation.widthOf(d)==823,
            "SNES 1080p llena alto "+d);
        check(Presentation.destSize(0,720,256,224,2)==0,"dest inválido");
        System.out.println("PresentationTest OK");
    }
}
