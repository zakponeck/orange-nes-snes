package com.zakponeck.orangenessnes;

import android.content.Context;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Lee la ROM desde su archivo original directo a memoria: ZIP y ROM suelta
 * no se copian ni se descomprimen de forma permanente en datos de la app.
 * La partida normal no crea temporales (el puente carga los bytes).
 */
final class RomLoader {
    private RomLoader() {}

    static byte[] load(Context ctx, File rom) throws Exception {
        RomRef ref = RomRef.read(rom);
        if (ref == null) {
            try (InputStream in = new FileInputStream(rom)) {
                return readLimited(in, RomRef.MAX_ROM_BYTES);
            }
        }
        Uri source = Uri.parse(ref.source);
        if ("zip".equals(ref.kind)) return loadZipEntry(ctx, source, ref);
        try (InputStream in = open(ctx, source)) {
            return readLimited(in, RomRef.MAX_ROM_BYTES);
        }
    }

    private static InputStream open(Context ctx, Uri uri) throws Exception {
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception(
                "sin acceso al archivo original (¿se movió o se borró?)");
        return in;
    }

    private static byte[] loadZipEntry(Context ctx, Uri source, RomRef ref)
            throws Exception {
        try (InputStream raw = open(ctx, source);
             ZipInputStream zip = new ZipInputStream(raw)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                if (entry.getName().equals(ref.entry)
                        || RomRef.baseName(entry.getName())
                                .equalsIgnoreCase(RomRef.baseName(ref.entry))) {
                    if (entry.getSize() > RomRef.MAX_ROM_BYTES)
                        throw new Exception("ROM demasiado grande en el ZIP");
                    return readLimited(zip, RomRef.MAX_ROM_BYTES);
                }
            }
        }
        throw new Exception("no se encontró el juego dentro del ZIP original");
    }

    static byte[] readLimited(InputStream in, long max) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > max) throw new Exception("ROM demasiado grande");
            bos.write(buf, 0, n);
        }
        if (bos.size() == 0) throw new Exception("ROM vacía");
        return bos.toByteArray();
    }

    /** Borra temporales de caché (HD pack a medias, etc.), nunca partidas. */
    static long cleanupTemps(Context ctx) {
        long freed = 0;
        File cache = ctx.getCacheDir();
        File[] files = cache == null ? null : cache.listFiles();
        if (files != null) for (File f : files) {
            String n = f.getName();
            if (n.startsWith("hdpack-tmp-") || n.startsWith("orange-archive")
                    || n.equals("romtemp")) freed += deleteRec(f);
        }
        return freed;
    }

    private static long deleteRec(File f) {
        long freed = 0;
        File[] children = f.listFiles();
        if (children != null) for (File c : children) freed += deleteRec(c);
        long len = f.isFile() ? f.length() : 0;
        if (f.delete()) freed += len;
        return freed;
    }
}
