package com.zakponeck.orangenessnes;

/** Lógica pura de ocultar/mostrar botones táctiles uno por uno (v1.5.9).
 *  Sin Android para poder probarla en JVM (tests/PadHiddenTest.java).
 *  El ámbito (scope) es el mismo que posiciones/tamaños: por juego si está
 *  activo, si no compartido por sistema+orientación. */
public final class PadHidden {
    private PadHidden(){}

    /** D-PAD (kind 2) y palanca analógica (kind 4) comparten clave DIR:
     *  cambiar de estilo no resucita las direcciones ocultas. */
    public static String canonical(String name,int kind){
        return (kind==2||kind==4)?"DIR":name;
    }

    /** Clave de preferencia del oculto; distinta de _x_/_y_/_s_ para que
     *  mostrar el botón conserve su posición y tamaño guardados. */
    public static String prefKey(String scope,String name,int kind){
        return scope+"_h_"+canonical(name,kind);
    }

    /** El ☰ (id -1) nunca se oculta: es la puerta al menú para mostrar
     *  los demás botones. Todo lo demás (incl. ↶ y la palanca) sí. */
    public static boolean hideable(int id){ return id!=-1; }

    /** Botones ocultables según sistema y estilo, en orden de la lista. */
    public static String[] hideableNames(boolean snes,boolean stick){
        String dir=stick?"PALANCA":"D-PAD";
        if(snes)return new String[]{dir,"B","A","SELECT","START","↶","Y","X","L","R"};
        return new String[]{dir,"B","A","SELECT","START","↶"};
    }
}
