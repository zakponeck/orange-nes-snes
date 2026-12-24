package com.zakponeck.orangenessnes;

import android.graphics.Bitmap;
import java.io.*;
import java.util.List;

/** Codificador GIF animado propio (GIF89a + LZW, paleta 3-3-2 de 256
 *  colores). Sin librerías externas. Pensado para clips cortos del juego:
 *  reduce cada fotograma a máx. 256 px de ancho antes de codificar. */
final class GifEncoder {
    private GifEncoder() {}

    static boolean encode(List<Bitmap> frames, int delayCs, File out) {
        if (frames == null || frames.size() < 2) return false;
        try (BufferedOutputStream o = new BufferedOutputStream(new FileOutputStream(out))) {
            Bitmap first = scaled(frames.get(0));
            int w = first.getWidth(), h = first.getHeight();
            writeAscii(o, "GIF89a");
            writeShort(o, w); writeShort(o, h);
            o.write(0xF7); // paleta global de 256 colores
            o.write(0);    // color de fondo
            o.write(0);    // aspecto
            for (int i = 0; i < 256; i++) { // paleta 3-3-2
                o.write(((i >> 5) & 7) * 255 / 7);
                o.write(((i >> 2) & 7) * 255 / 7);
                o.write((i & 3) * 255 / 3);
            }
            // Extensión de repetición infinita (NETSCAPE2.0)
            o.write(0x21); o.write(0xFF); o.write(11);
            writeAscii(o, "NETSCAPE2.0");
            o.write(3); o.write(1); writeShort(o, 0); o.write(0);
            for (Bitmap src : frames) {
                Bitmap bmp = scaled(src);
                if (bmp.getWidth() != w || bmp.getHeight() != h)
                    bmp = Bitmap.createScaledBitmap(bmp, w, h, false);
                // Control gráfico: retardo entre fotogramas
                o.write(0x21); o.write(0xF9); o.write(4); o.write(0);
                writeShort(o, Math.max(2, delayCs));
                o.write(0); o.write(0);
                // Descriptor de imagen
                o.write(0x2C);
                writeShort(o, 0); writeShort(o, 0);
                writeShort(o, w); writeShort(o, h);
                o.write(0); // sin paleta local
                int[] px = new int[w * h];
                bmp.getPixels(px, 0, w, 0, 0, w, h);
                byte[] idx = new byte[w * h];
                for (int i = 0; i < px.length; i++) {
                    int c = px[i];
                    idx[i] = (byte) ((((c >> 16) & 0xFF) >> 5) << 5
                        | (((c >> 8) & 0xFF) >> 5) << 2
                        | ((c & 0xFF) >> 6));
                }
                writeLzw(o, idx);
                if (bmp != src) bmp.recycle();
            }
            o.write(0x3B); // fin
            o.flush();
            return out.length() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static Bitmap scaled(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        if (w <= 256) return src;
        int nh = Math.max(1, h * 256 / w);
        return Bitmap.createScaledBitmap(src, 256, nh, false);
    }

    private static void writeAscii(OutputStream o, String s) throws IOException {
        for (int i = 0; i < s.length(); i++) o.write(s.charAt(i));
    }
    private static void writeShort(OutputStream o, int v) throws IOException {
        o.write(v & 0xFF); o.write((v >> 8) & 0xFF);
    }

    /** LZW GIF con tamaño mínimo de código 8 (paleta de 256). */
    private static void writeLzw(OutputStream o, byte[] idx) throws IOException {
        final int minCode = 8, clear = 1 << minCode, eoi = clear + 1;
        o.write(minCode);
        SubBlockWriter bw = new SubBlockWriter(o);
        BitWriter bits = new BitWriter(bw);
        java.util.HashMap<Integer, Integer> table = new java.util.HashMap<>();
        int nextCode = eoi + 1, codeSize = minCode + 1;
        bits.write(clear, codeSize);
        int prefix = idx[0] & 0xFF;
        for (int i = 1; i < idx.length; i++) {
            int k = idx[i] & 0xFF;
            int key = (prefix << 8) | k;
            Integer code = table.get(key);
            if (code != null) { prefix = code; continue; }
            bits.write(prefix, codeSize);
            if (nextCode < 4096) {
                table.put(key, nextCode++);
                if (nextCode > (1 << codeSize) && codeSize < 12) codeSize++;
            } else {
                bits.write(clear, codeSize);
                table.clear();
                nextCode = eoi + 1; codeSize = minCode + 1;
            }
            prefix = k;
        }
        bits.write(prefix, codeSize);
        bits.write(eoi, codeSize);
        bits.flush();
        bw.finish();
    }

    private static final class SubBlockWriter {
        final OutputStream out; final byte[] buf = new byte[255]; int n = 0;
        SubBlockWriter(OutputStream out) { this.out = out; }
        void write(int b) throws IOException {
            buf[n++] = (byte) b;
            if (n == 255) flushBlock();
        }
        void flushBlock() throws IOException {
            if (n == 0) return;
            out.write(n); out.write(buf, 0, n); n = 0;
        }
        void finish() throws IOException { flushBlock(); out.write(0); }
    }

    private static final class BitWriter {
        final SubBlockWriter out; int acc = 0, accBits = 0;
        BitWriter(SubBlockWriter out) { this.out = out; }
        void write(int code, int size) throws IOException {
            acc |= code << accBits; accBits += size;
            while (accBits >= 8) { out.write(acc & 0xFF); acc >>= 8; accBits -= 8; }
        }
        void flush() throws IOException {
            if (accBits > 0) { out.write(acc & 0xFF); acc = 0; accBits = 0; }
        }
    }
}
