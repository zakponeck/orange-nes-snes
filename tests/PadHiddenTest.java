package com.zakponeck.orangenessnes;
import java.util.*;
public class PadHiddenTest {
    static void check(boolean ok,String msg){ if(!ok)throw new AssertionError(msg); }
    public static void main(String[] a){
        // Conjuntos NES vs SNES, con D-PAD y con palanca
        List<String> nes=Arrays.asList(PadHidden.hideableNames(false,false));
        check(nes.equals(Arrays.asList("D-PAD","B","A","SELECT","START","↶")),"set NES "+nes);
        check(!nes.contains("X")&&!nes.contains("Y")&&!nes.contains("L")&&!nes.contains("R"),
            "NES sin X/Y/L/R");
        List<String> snes=Arrays.asList(PadHidden.hideableNames(true,true));
        check(snes.containsAll(Arrays.asList("PALANCA","B","A","SELECT","START","↶","Y","X","L","R"))
            &&snes.size()==10,"set SNES palanca "+snes);
        check(Arrays.asList(PadHidden.hideableNames(true,false)).contains("D-PAD"),"SNES d-pad");
        check(!nes.contains("☰")&&!snes.contains("☰"),"menu nunca ocultable en lista");
        check(!PadHidden.hideable(-1),"menu id -1 no ocultable");
        check(PadHidden.hideable(-2)&&PadHidden.hideable(-3)&&PadHidden.hideable(0),
            "rewind/direcciones/botones si ocultables");
        // D-PAD y palanca comparten oculto al cambiar de estilo
        String scope="v11_snes_2";
        check(PadHidden.prefKey(scope,"D-PAD",2).equals(PadHidden.prefKey(scope,"PALANCA",4)),
            "DIR compartido d-pad/palanca");
        check(PadHidden.prefKey(scope,"D-PAD",2).equals(scope+"_h_DIR"),"clave DIR");
        // Ambito: orientacion, sistema y por-juego separan el oculto
        check(!PadHidden.prefKey("v11_nes_1","A",0).equals(PadHidden.prefKey("v11_nes_2","A",0)),
            "vertical != horizontal");
        check(!PadHidden.prefKey("v11_nes_1","A",0).equals(PadHidden.prefKey("v11_snes_1","A",0)),
            "NES != SNES");
        check(!PadHidden.prefKey("v11_game_Juego.nes_nes_1","A",0)
                .equals(PadHidden.prefKey("v11_nes_1","A",0)),"por juego != compartido");
        // Mostrar no pisa posicion/tamano: claves distintas
        String hk=PadHidden.prefKey(scope,"A",0);
        check(!hk.equals(scope+"_x_A")&&!hk.equals(scope+"_y_A")&&!hk.equals(scope+"_s_A"),
            "oculto no pisa posicion/tamano");
        // Cada boton su clave (ocultar uno no oculta otro)
        Set<String> keys=new HashSet<>();
        for(String n:PadHidden.hideableNames(true,false))
            check(keys.add(PadHidden.prefKey(scope,n,n.equals("D-PAD")?2:0)),"clave unica "+n);
        System.out.println("PadHiddenTest OK");
    }
}
