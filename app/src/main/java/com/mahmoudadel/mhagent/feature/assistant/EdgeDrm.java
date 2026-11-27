package com.mahmoudadel.mhagent.feature.assistant;

// Port of edge-tts 7.3.1 DRM implementation, Copyright edge-tts contributors, LGPL-3.0-or-later.
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.*;

public final class EdgeDrm {
    private static final long MASK = 0xFFFFFFFFL;
    private static final String TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4";
    private static final double WIN_EPOCH = 11644473600.0;
    private static final long[] INITIAL = {
        0x6A09E667L,0xBB67AE85L,0x3C6EF372L,0xA54FF53AL,0x510E527FL,0x9B05688CL,0x1F83D9ABL,0x5BE0CD19L
    };
    private static final long[] STATE = {
        0xFD9FBEA2L,0x91243CE7L,0xBE499094L,0xCD2E1E0AL,0x6C006F49L,0x04BD35ABL,0xFEB0A7E4L,0x03EFFBD2L
    };
    private static final long[] SCHEDULE = {
        0xEB24BF9EL,0x1558691FL,0xA0C09EE2L,0x0CFA32BAL,0xA622EE8CL,0xD1DD9491L,0xC0DD25A0L,0xF9E70AB6L,
        0xF0C31573L,0x7058CE4EL,0x7188E606L,0x00E5AB33L,0xD258B060L,0x72766564L
    };
    private static final long[] ROUND_CONSTANTS = {
        0x428A2F98L,0x71374491L,0xB5C0FBCFL,0xE9B5DBA5L,0x3956C25BL,0x59F111F1L,0x923F82A4L,0xAB1C5ED5L,
        0xD807AA98L,0x12835B01L,0x243185BEL,0x550C7DC3L,0x72BE5D74L,0x80DEB1FEL,0x9BDC06A7L,0xC19BF174L,
        0xE49B69C1L,0xEFBE4786L,0x0FC19DC6L,0x240CA1CCL,0x2DE92C6FL,0x4A7484AAL,0x5CB0A9DCL,0x76F988DAL,
        0x983E5152L,0xA831C66DL,0xB00327C8L,0xBF597FC7L,0xC6E00BF3L,0xD5A79147L,0x06CA6351L,0x14292967L,
        0x27B70A85L,0x2E1B2138L,0x4D2C6DFCL,0x53380D13L,0x650A7354L,0x766A0ABBL,0x81C2C92EL,0x92722C85L,
        0xA2BFE8A1L,0xA81A664BL,0xC24B8B70L,0xC76C51A3L,0xD192E819L,0xD6990624L,0xF40E3585L,0x106AA070L,
        0x19A4C116L,0x1E376C08L,0x2748774CL,0x34B0BCB5L,0x391C0CB3L,0x4ED8AA4AL,0x5B9CCA4FL,0x682E6FF3L,
        0x748F82EEL,0x78A5636FL,0x84C87814L,0x8CC70208L,0x90BEFFFAL,0xA4506CEBL,0xBEF9A3F7L,0xC67178F2L
    };
    private static final long[] BLOCK_CONSTANTS = new long[64];
    static {
        System.arraycopy(ROUND_CONSTANTS, 0, BLOCK_CONSTANTS, 0, 14);
        BLOCK_CONSTANTS[14] = 0xC9DC06A7L;
        System.arraycopy(ROUND_CONSTANTS, 15, BLOCK_CONSTANTS, 15, 49);
    }
    private static final long[][] COEFFICIENTS = {
        {0xE82E91B1L,0xB32700D0L},{0x44DE24C6L,0x88DFF51DL},{0x3BEB65BCL,0x29514038L},{0xC89C5933L,0xB328CBDFL},
        {0x8D1EC211L,0xD405B4D5L},{0x314EF5D5L,0x26E55F3CL},{0xE92491B1L,0x607801C6L},{0xF0A5B9D5L,0x82B2C1FBL},
        {0x06064CF3L,0xFA51A3DAL},{0xDA79FA60L,0x207CC464L},{0xBED20560L,0x3C3C74F3L},{0x89F9C9F8L,0xD2D14B61L},
        {0x35FA38C6L,0xBB04A2C1L},{0xCB49E3C6L,0xC5626167L}
    };
    private static final long FACTOR = 0x82893933L;
    private static final long ADJ0 = 0xF2F90B1AL;
    private static final long ADJ1 = 0x0B1A0000L;

    private static long rol16(long v) { v &= MASK; return ((v << 16) | (v >>> 16)) & MASK; }
    private static long sigma0(long v) { return ((v >>> 7) ^ (v << 25) ^ (v >>> 18) ^ (v << 14) ^ (v >>> 3)) & MASK; }
    private static long sigma1(long v) { return ((v >>> 17) ^ (v << 15) ^ (v >>> 19) ^ (v << 13) ^ (v >>> 10)) & MASK; }

    private static long[] wordsLe4Even(byte[] data) {
        int paddedLen = data.length + ((-data.length) % 4 + 4) % 4;
        byte[] padded = Arrays.copyOf(data, paddedLen);
        int count = paddedLen / 4;
        long[] words = new long[count + (count % 2 == 0 ? 0 : 1)];
        ByteBuffer bb = ByteBuffer.wrap(padded).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < count; i++) words[i] = bb.getInt(i * 4) & MASK;
        return words;
    }

    private static long[] sha256Rounds(long[] state, long[] words, int firstRound) {
        long a=state[0],b=state[1],c=state[2],d=state[3],e=state[4],f=state[5],g=state[6],h=state[7];
        long[] constants = firstRound == 14 ? BLOCK_CONSTANTS : ROUND_CONSTANTS;
        int aligned = Math.min(64, ((firstRound + 7) / 8) * 8);
        // fallback: full explicit loops
        a=state[0];b=state[1];c=state[2];d=state[3];e=state[4];f=state[5];g=state[6];h=state[7];
        for (int index = firstRound; index < aligned; index++) {
            long rotE = e * 0x100000001L;
            long rotA = a * 0x100000001L;
            long t1 = h + ((rotE >>> 6) ^ (rotE >>> 11) ^ (rotE >>> 25)) + (g ^ (e & (f ^ g))) + constants[index] + words[index];
            long t2 = ((rotA >>> 2) ^ (rotA >>> 13) ^ (rotA >>> 22)) + ((a & b) | (c & (a | b)));
            long na = (t1 + t2) & MASK;
            long ne = (d + t1) & MASK;
            h=g; g=f; f=e; e=ne; d=c; c=b; b=a; a=na;
        }
        for (int index = aligned; index < 64; index += 8) {
            long rotE, rotA, t1, t2;
            rotE = e * 0x100000001L; rotA = a * 0x100000001L;
            t1 = h + ((rotE>>>6)^(rotE>>>11)^(rotE>>>25)) + (g ^ (e & (f ^ g))) + constants[index] + words[index];
            t2 = ((rotA>>>2)^(rotA>>>13)^(rotA>>>22)) + ((a & b) | (c & (a | b)));
            d = (d + t1) & MASK;
            h = (t1 + t2) & MASK;
            rotE = d * 0x100000001L; rotA = h * 0x100000001L;
            t1 = g + ((rotE>>>6)^(rotE>>>11)^(rotE>>>25)) + (f ^ (d & (e ^ f))) + constants[index+1] + words[index+1];
            t2 = ((rotA>>>2)^(rotA>>>13)^(rotA>>>22)) + ((h & a) | (b & (h | a)));
            c = (c + t1) & MASK;
            g = (t1 + t2) & MASK;
            rotE = c * 0x100000001L; rotA = g * 0x100000001L;
            t1 = f + ((rotE>>>6)^(rotE>>>11)^(rotE>>>25)) + (e ^ (c & (d ^ e))) + constants[index+2] + words[index+2];
            t2 = ((rotA>>>2)^(rotA>>>13)^(rotA>>>22)) + ((g & h) | (a & (g | h)));
            b = (b + t1) & MASK;
            f = (t1 + t2) & MASK;
            rotE = b * 0x100000001L; rotA = f * 0x100000001L;
            t1 = e + ((rotE>>>6)^(rotE>>>11)^(rotE>>>25)) + (d ^ (b & (c ^ d))) + constants[index+3] + words[index+3];
            t2 = ((rotA>>>2)^(rotA>>>13)^(rotA>>>22)) + ((f & g) | (h & (f | g)));
            a = (a + t1) & MASK;
            e = (t1 + t2) & MASK;
            rotE = a * 0x100000001L; rotA = e * 0x100000001L;
            t1 = d + ((rotE>>>6)^(rotE>>>11)^(rotE>>>25)) + (c ^ (a & (b ^ c))) + constants[index+4] + words[index+4];
            t2 = ((rotA>>>2)^(rotA>>>13)^(rotA>>>22)) + ((e & f) | (g & (e | f)));
            h = (h + t1) & MASK;
            d = (t1 + t2) & MASK;
            rotE = h * 0x100000001L; rotA = d * 0x100000001L;
            t1 = c + ((rotE>>>6)^(rotE>>>11)^(rotE>>>25)) + (b ^ (h & (a ^ b))) + constants[index+5] + words[index+5];
            t2 = ((rotA>>>2)^(rotA>>>13)^(rotA>>>22)) + ((d & e) | (f & (d | e)));
            g = (g + t1) & MASK;
            c = (t1 + t2) & MASK;
            rotE = g * 0x100000001L; rotA = c * 0x100000001L;
            t1 = b + ((rotE>>>6)^(rotE>>>11)^(rotE>>>25)) + (a ^ (g & (h ^ a))) + constants[index+6] + words[index+6];
            t2 = ((rotA>>>2)^(rotA>>>13)^(rotA>>>22)) + ((c & d) | (e & (c | d)));
            f = (f + t1) & MASK;
            b = (t1 + t2) & MASK;
            rotE = f * 0x100000001L; rotA = b * 0x100000001L;
            t1 = a + ((rotE>>>6)^(rotE>>>11)^(rotE>>>25)) + (h ^ (f & (g ^ h))) + constants[index+7] + words[index+7];
            t2 = ((rotA>>>2)^(rotA>>>13)^(rotA>>>22)) + ((b & c) | (d & (b | c)));
            e = (e + t1) & MASK;
            a = (t1 + t2) & MASK;
        }
        return new long[]{a,b,c,d,e,f,g,h};
    }
    private static long a_old(long x, long y){return x;}

    private static void expandSchedule(List<Long> words, int firstWord) {
        for (int index = firstWord; index < 64; index++) {
            long x = words.get(index-2), y = words.get(index-15);
            long s1 = ((x >>> 17) ^ (x << 15) ^ (x >>> 19) ^ (x << 13) ^ (x >>> 10));
            long s0 = ((y >>> 7) ^ (y << 25) ^ (y >>> 18) ^ (y << 14) ^ (y >>> 3));
            words.add((s1 + words.get(index-7) + s0 + words.get(index-16)) & MASK);
        }
    }

    private static long[] sha256Init(byte[] first7) {
        List<Long> words = new ArrayList<>(Collections.nCopies(14, 0L));
        words.add(((first7[0]&0xFFL)<<16) | ((first7[1]&0xFFL)<<8) | (first7[2]&0xFFL));
        words.add(((first7[3]&0xFFL)<<24) | ((first7[4]&0xFFL)<<16) | ((first7[5]&0xFFL)<<8) | (first7[6]&0xFFL));
        for (int index = 16; index < 30; index++) {
            long value = SCHEDULE[index-16];
            if (index-2 >= 14) value += (index == 16 ? (sigma1(words.get(index-2)) ^ 0x000B92C0L) : sigma1(words.get(index-2))) & MASK;
            if (index-7 >= 14) value += words.get(index-7);
            if (index-15 >= 14) value += (index == 29 ? (sigma0(words.get(index-15)) ^ 0x059C0B80L) : sigma0(words.get(index-15))) & MASK;
            words.add(value & MASK);
        }
        words.add((sigma1(words.get(28)) + words.get(23) + sigma0(words.get(15)) + words.get(14) + 0xC9DC06A7L - ROUND_CONSTANTS[14]) & MASK);
        expandSchedule(words, 31);
        long[] w = words.stream().mapToLong(Long::longValue).toArray();
        long[] working = sha256Rounds(STATE, w, 14);
        long[] out = new long[8];
        for (int i=0;i<8;i++) out[i] = (INITIAL[i] + working[i]) & MASK;
        return out;
    }

    private static byte[] sha256Digest(byte[] data) {
        if (data.length < 7) throw new IllegalArgumentException();
        long length = 57L + data.length;
        ByteArrayOutputStreamLite out = new ByteArrayOutputStreamLite();
        out.write(data, 7, data.length-7);
        out.write(0x80);
        int pad = (int) (((55 - length) % 64 + 64) % 64);
        for (int i=0;i<pad;i++) out.write(0);
        ByteBuffer bb = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN);
        bb.putLong(length * 8);
        out.write(bb.array(), 0, 8);
        byte[] padded = out.toByteArray();
        long[] state = sha256Init(Arrays.copyOf(data, 7));
        for (int offset=0; offset<padded.length; offset+=64) {
            List<Long> words = new ArrayList<>(64);
            ByteBuffer wb = ByteBuffer.wrap(padded, offset, 64).slice().order(ByteOrder.BIG_ENDIAN);
            for (int i=0;i<16;i++) words.add(wb.getInt(i*4) & MASK);
            expandSchedule(words, 16);
            long[] w = words.stream().mapToLong(Long::longValue).toArray();
            long[] working = sha256Rounds(state, w, 0);
            for (int i=0;i<8;i++) state[i] = (state[i] + working[i]) & MASK;
        }
        ByteBuffer result = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN);
        for (long s : state) result.putInt((int) s);
        return result.array();
    }

    private static long[] cs64Digest(byte[] data, byte[] digest) {
        long keyA = ByteBuffer.wrap(digest).order(ByteOrder.LITTLE_ENDIAN).getInt(0) & MASK;
        long keyB = ByteBuffer.wrap(digest).order(ByteOrder.LITTLE_ENDIAN).getInt(4) & MASK;
        keyA |= 1; keyB |= 1;
        long[] factors = {(keyA * FACTOR) & MASK, (keyB * FACTOR) & MASK};
        List<Long> terms = new ArrayList<>();
        List<Long> offsets = new ArrayList<>();
        for (int i=0;i<COEFFICIENTS.length;i++) {
            terms.add((COEFFICIENTS[i][0] * factors[i % 2]) & MASK);
            offsets.add(COEFFICIENTS[i][1]);
        }
        long[] words = wordsLe4Even(concat(new byte[]{0}, data));
        for (int i=0;i<words.length;i++) {
            long word = words[i];
            long term = word * (i % 2 == 0 ? keyA : keyB);
            long offset = rol16(word) * (i % 2 == 0 ? 0xEF0569FBL : 0xC31713DBL);
            if (i == 0) { term += ADJ0 * factors[0]; offset += ADJ1; }
            terms.add(term & MASK);
            offsets.add(offset & MASK);
        }
        long swapAcc = 0, swapLast = 0, state = 0, acc = 0;
        for (int index=0; index<terms.size(); index+=2) {
            long x = terms.get(index), y = terms.get(index+1);
            long t = rol16((offsets.get(index) + x) & MASK);
            long q = (t * 0x76F50F34L) & MASK;
            swapAcc += (rol16(q) * 0xC3EFEA97L + q) & MASK;
            t = rol16((offsets.get(index+1) + y) & MASK);
            q = (t * 0x1881CE3CL) & MASK;
            swapLast = (rol16(q) * 0x35BD1EC9L + q) & MASK;
            swapAcc = (swapAcc + swapLast) & MASK;

            state = (state * keyA + x) & MASK;
            state = (rol16(state) * 0xCF98B111L) & MASK;
            state = (rol16(state) * 0x87085B9FL) & MASK;
            state = (rol16(state) * 0x12CEB96DL) & MASK;
            state = (rol16(state) * 0x257E1D83L) & MASK;
            acc += state;
            t = (state * keyB + y) & MASK;
            t = (rol16(t) * 0xA27416F5L) & MASK;
            t = (rol16(t) * 0xD38396FFL) & MASK;
            state = (rol16((rol16(t) * 0x7C932B89L) & MASK) * 0xBFA49F69L) & MASK;
            acc = (acc + state) & MASK;
        }
        return new long[]{swapLast ^ state, swapAcc ^ acc};
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    public static String generate(double unixSeconds) {
        double ticks = unixSeconds;
        ticks += WIN_EPOCH;
        ticks -= ticks % 300;
        ticks *= 1e7;
        String str = String.format(Locale.US, "%.0f", ticks) + TOKEN;
        byte[] data = str.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] digest = sha256Digest(data);
        long[] cs = cs64Digest(data, digest);
        ByteBuffer csBuf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        csBuf.putInt((int) cs[0]); csBuf.putInt((int) cs[1]);
        StringBuilder sb = new StringBuilder();
        for (byte b : csBuf.array()) sb.append(String.format(Locale.US, "%02X", b));
        sb.append('-');
        for (byte b : digest) sb.append(String.format(Locale.US, "%02X", b));
        return sb.toString();
    }

    public static void main(String[] args) {
        double[] tests = {1732000000.0, 1764000000.123, 1700000000.0, 1764300000.0};
        for (double t : tests) System.out.println((long)t + " " + generate(t));
    }

    static class ByteArrayOutputStreamLite extends java.io.ByteArrayOutputStream {
        public void write(byte[] b, int off, int len) { super.write(b, off, len); }
        public void write(int b) { super.write(b); }
        public void write(byte[] b, int off, int len, int x) { super.write(b, off, len); }
    }
}
