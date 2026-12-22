package com.zakponeck.orangenessnes;
import java.util.*;
import java.util.zip.CRC32;
/** Parches IPS/UPS/BPS con CRC (lógica propia, probada en Orange GBA). */
final class PatchLogic {
    private PatchLogic() {}

    // ---------- Parches IPS / UPS / BPS ----------
    static byte[] applyPatch(byte[] rom, byte[] patch, String name) throws Exception {
        if (rom == null || patch == null) throw new Exception("ROM o parche vacío");
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".ips") || startsWith(patch, "PATCH")) return applyIps(rom, patch);
        if (lower.endsWith(".ups") || startsWith(patch, "UPS1")) return applyUps(rom, patch);
        if (lower.endsWith(".bps") || startsWith(patch, "BPS1")) return applyBps(rom, patch);
        throw new Exception("formato no reconocido (IPS/UPS/BPS)");
    }

    private static boolean startsWith(byte[] d, String s) {
        if (d.length < s.length()) return false;
        for (int i = 0; i < s.length(); i++) if (d[i] != (byte) s.charAt(i)) return false;
        return true;
    }

    private static byte[] applyIps(byte[] rom, byte[] p) throws Exception {
        if (!startsWith(p, "PATCH")) throw new Exception("IPS inválido");
        byte[] out = Arrays.copyOf(rom, rom.length);
        int pos = 5;
        while (pos + 3 <= p.length) {
            if (p[pos] == 'E' && p[pos + 1] == 'O' && p[pos + 2] == 'F') { pos += 3; break; }
            int off = ((p[pos] & 0xFF) << 16) | ((p[pos + 1] & 0xFF) << 8) | (p[pos + 2] & 0xFF);
            pos += 3;
            if (pos + 2 > p.length) throw new Exception("IPS truncado");
            int size = ((p[pos] & 0xFF) << 8) | (p[pos + 1] & 0xFF);
            pos += 2;
            if (size == 0) {
                if (pos + 3 > p.length) throw new Exception("IPS truncado");
                int rle = ((p[pos] & 0xFF) << 8) | (p[pos + 1] & 0xFF);
                byte val = p[pos + 2];
                pos += 3;
                out = ensure(out, off + rle);
                Arrays.fill(out, off, off + rle, val);
            } else {
                if (pos + size > p.length) throw new Exception("IPS truncado");
                out = ensure(out, off + size);
                System.arraycopy(p, pos, out, off, size);
                pos += size;
            }
        }
        if (pos + 3 <= p.length) {
            int trunc = ((p[pos] & 0xFF) << 16) | ((p[pos + 1] & 0xFF) << 8) | (p[pos + 2] & 0xFF);
            if (trunc > 0 && trunc < out.length) out = Arrays.copyOf(out, trunc);
        }
        return out;
    }

    private static byte[] ensure(byte[] a, int n) {
        if (n < 0 || n > 64 * 1024 * 1024) throw new IllegalArgumentException("parche demasiado grande");
        return n <= a.length ? a : Arrays.copyOf(a, n);
    }

    private static final class Varint {
        int pos;
        long read(byte[] p) throws Exception {
            long v = 0;
            int shift = 0;
            while (pos < p.length) {
                int b = p[pos++] & 0xFF;
                v += (long) (b & 0x7F) << shift;
                if ((b & 0x80) != 0) return v;
                shift += 7;
                v += 1L << shift;
                if (shift > 35) throw new Exception("varint inválido");
            }
            throw new Exception("parche truncado");
        }
    }

    private static long crc32(byte[] d, int off, int len) {
        CRC32 c = new CRC32();
        c.update(d, off, len);
        return c.getValue();
    }

    private static long le32(byte[] d, int off) {
        return (d[off] & 0xFFL) | ((d[off + 1] & 0xFFL) << 8)
                | ((d[off + 2] & 0xFFL) << 16) | ((d[off + 3] & 0xFFL) << 24);
    }

    private static int checkedSize(long n, String what) throws Exception {
        if (n < 0 || n > 64L * 1024 * 1024) throw new Exception(what + " demasiado grande");
        return (int) n;
    }

    private static byte[] applyUps(byte[] rom, byte[] p) throws Exception {
        if (!startsWith(p, "UPS1") || p.length < 18) throw new Exception("UPS inválido");
        Varint v = new Varint();
        v.pos = 4;
        long inSize = v.read(p);
        int outSize = checkedSize(v.read(p), "UPS");
        if (inSize != rom.length)
            throw new Exception("UPS es para otra ROM (tamaño " + inSize + " ≠ " + rom.length + ")");
        if (crc32(p, 0, p.length - 4) != le32(p, p.length - 4))
            throw new Exception("UPS: CRC del parche no coincide");
        byte[] out = Arrays.copyOf(rom, outSize);
        int outPos = 0;
        int end = p.length - 12;
        while (v.pos < end) {
            long skip = v.read(p);
            if (skip > outSize) throw new Exception("UPS fuera de rango");
            outPos += (int) skip;
            while (v.pos < end) {
                int b = p[v.pos++] & 0xFF;
                if (b == 0) { outPos++; break; }
                if (outPos >= out.length) throw new Exception("UPS fuera de rango");
                out[outPos] = (byte) ((outPos < rom.length ? rom[outPos] : 0) ^ b);
                outPos++;
            }
        }
        if (crc32(rom, 0, rom.length) != le32(p, p.length - 12))
            throw new Exception("UPS: CRC de ROM no coincide");
        if (crc32(out, 0, out.length) != le32(p, p.length - 8))
            throw new Exception("UPS: CRC de salida no coincide");
        return out;
    }

    private static byte[] applyBps(byte[] rom, byte[] p) throws Exception {
        if (!startsWith(p, "BPS1") || p.length < 16) throw new Exception("BPS inválido");
        Varint v = new Varint();
        v.pos = 4;
        long inSize = v.read(p);
        int outSize = checkedSize(v.read(p), "BPS");
        long meta = v.read(p);
        if (meta < 0 || v.pos + meta > p.length - 12) throw new Exception("BPS inválido");
        v.pos += (int) meta;
        if (inSize != rom.length)
            throw new Exception("BPS es para otra ROM (tamaño " + inSize + " ≠ " + rom.length + ")");
        if (crc32(p, 0, p.length - 4) != le32(p, p.length - 4))
            throw new Exception("BPS: CRC del parche no coincide");
        byte[] out = new byte[outSize];
        int outPos = 0, srcRel = 0, tgtRel = 0;
        int end = p.length - 12;
        while (v.pos < end && outPos < out.length) {
            long cmd = v.read(p);
            int action = (int) (cmd & 3);
            long lenLong = (cmd >> 2) + 1;
            if (lenLong > out.length) throw new Exception("BPS fuera de rango");
            int len = (int) lenLong;
            if (action == 0) {
                for (int i = 0; i < len; i++) {
                    if (outPos >= out.length || outPos >= rom.length)
                        throw new Exception("BPS fuera de rango");
                    out[outPos] = rom[outPos];
                    outPos++;
                }
            } else if (action == 1) {
                for (int i = 0; i < len; i++) {
                    if (outPos >= out.length || v.pos >= end)
                        throw new Exception("BPS truncado");
                    out[outPos++] = p[v.pos++];
                }
            } else if (action == 2) {
                long d = v.read(p);
                srcRel += ((d & 1) != 0 ? -1 : 1) * (int) (d >> 1);
                for (int i = 0; i < len; i++) {
                    if (outPos >= out.length || srcRel < 0 || srcRel >= rom.length)
                        throw new Exception("BPS fuera de rango");
                    out[outPos++] = rom[srcRel++];
                }
            } else {
                long d = v.read(p);
                tgtRel += ((d & 1) != 0 ? -1 : 1) * (int) (d >> 1);
                for (int i = 0; i < len; i++) {
                    if (outPos >= out.length || tgtRel < 0 || tgtRel >= outPos)
                        throw new Exception("BPS fuera de rango");
                    out[outPos++] = out[tgtRel++];
                }
            }
        }
        if (outPos != out.length) throw new Exception("BPS incompleto");
        if (crc32(rom, 0, rom.length) != le32(p, p.length - 12))
            throw new Exception("BPS: CRC de ROM no coincide");
        if (crc32(out, 0, out.length) != le32(p, p.length - 8))
            throw new Exception("BPS: CRC de salida no coincide");
        return out;
    }
}
