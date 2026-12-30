package dev.lukelefox.remoteir;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;

/**
 * Builds the binary payloads understood by the IR keymap service
 * (fe151500-...) of Amazon BLE remotes. Plain JDK, no Android classes,
 * so it can be unit-tested on a PC.
 *
 * Table   = count(1) + rows + SHA-256(count + rows)
 * Row     = scanId(1) actionCount(1) actionsLen(2 LE) actions
 * Action  = type(1) 0(1) len(2 LE) header(ASCII) 0x00 timings(2 LE each, 10 µs units)
 * Header  = "f[freq]c[duty]l[count][0]r[0]d[postDelayMs]t[0]"
 */
public final class IrTable {

    /** Button on the remote: name, scan id on the remote, post delay, action type. */
    public enum Key {
        POWER("Power", 2, 1000, 6),
        VOLUME_UP("VolumeUp", 6, 0, 3),
        VOLUME_DOWN("VolumeDown", 9, 0, 3),
        MUTE("Mute", 18, 120, 3);

        public final String id;
        public final int scanId;
        public final int postDelayMs;
        public final int actionType;

        Key(String id, int scanId, int postDelayMs, int actionType) {
            this.id = id;
            this.scanId = scanId;
            this.postDelayMs = postDelayMs;
            this.actionType = actionType;
        }

        public static Key byId(String id) {
            for (Key k : values()) if (k.id.equals(id)) return k;
            return null;
        }
    }

    /** One IR signal: carrier, duty cycle in %, timings in 10 µs units (mark first). */
    public static final class Signal {
        public final Key key;
        public final int frequency;
        public final int duty;
        public final int[] timings;

        public Signal(Key key, int frequency, int duty, int[] timings) {
            this.key = key;
            this.frequency = frequency;
            this.duty = duty;
            this.timings = timings;
        }
    }

    private IrTable() {}

    static byte[] action(Signal s) {
        String hdr = "f[" + s.frequency + "]c[" + s.duty + "]l[" + s.timings.length
                + "][0]r[0]d[" + s.key.postDelayMs + "]t[0]";
        byte[] h = hdr.getBytes(StandardCharsets.US_ASCII);
        int len = h.length + 1 + s.timings.length * 2;
        if (len > 0xFFFF) throw new IllegalArgumentException("IR signal too long");
        ByteBuffer b = ByteBuffer.allocate(4 + len).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) s.key.actionType).put((byte) 0).putShort((short) len);
        b.put(h).put((byte) 0);
        for (int t : s.timings) b.putShort((short) Math.max(1, Math.min(32767, t)));
        return b.array();
    }

    /** One table row (also the payload of a single test blast). */
    public static byte[] row(Signal s) {
        byte[] a = action(s);
        ByteBuffer b = ByteBuffer.allocate(4 + a.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) s.key.scanId).put((byte) 1).putShort((short) a.length).put(a);
        return b.array();
    }

    /** Full table for the given signals, in the order given, with its SHA-256. */
    public static byte[] table(List<Signal> signals) {
        try {
            ByteArrayOutputStream t = new ByteArrayOutputStream();
            t.write(signals.size());
            for (Signal s : signals) t.write(row(s));
            byte[] body = t.toByteArray();
            byte[] sha = MessageDigest.getInstance("SHA-256").digest(body);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(body);
            out.write(sha);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Table with a single placeholder row on scan id 0, which no key uses: the remote
     * refuses a table with no rows, and keys without a row stay normal Bluetooth keys.
     */
    public static byte[] neutralTable() {
        byte[] h = "f[38000]c[33]l[2][0]r[0]d[0]t[0]".getBytes(StandardCharsets.US_ASCII);
        int len = h.length + 1 + 4;
        ByteBuffer a = ByteBuffer.allocate(4 + len).order(ByteOrder.LITTLE_ENDIAN);
        a.put((byte) 3).put((byte) 0).putShort((short) len).put(h).put((byte) 0).putShort((short) 1).putShort((short) 1);
        ByteBuffer r = ByteBuffer.allocate(4 + a.capacity()).order(ByteOrder.LITTLE_ENDIAN);
        r.put((byte) 0).put((byte) 1).putShort((short) a.capacity()).put(a.array());
        return withCount(1, r.array());
    }

    private static byte[] withCount(int n, byte[] rows) {
        try {
            ByteArrayOutputStream t = new ByteArrayOutputStream();
            t.write(n);
            t.write(rows);
            byte[] body = t.toByteArray();
            t.write(MessageDigest.getInstance("SHA-256").digest(body));
            return t.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** CONTROL command that announces a table (op 0x02) or a blast of {@code len} bytes. */
    public static byte[] announce(UUID id, int len) {
        ByteBuffer b = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 0x02).put((byte) 0x01).put(uuid(id)).put((byte) 0).put((byte) 0);
        b.putShort((short) len);
        return b.array();
    }

    public static final int BLAST_WAIT = 0, BLAST_CONFIRMED = 1, BLAST_UNCONFIRMED = 2, BLAST_FAILED = 3;

    /**
     * Meaning of one read of BLAST after a test signal; {@code last}: no more reads will follow.
     * Some third-party remotes always return an empty value, even if everything else works.
     */
    public static int blastResult(byte[] v, boolean last) {
        if (v.length > 0 && v[0] == 0x02) return BLAST_CONFIRMED;
        if (!last) return BLAST_WAIT;
        return v.length == 0 ? BLAST_UNCONFIRMED : BLAST_FAILED;
    }

    /** CONTROL command that makes table {@code id} the active one. */
    public static byte[] activate(UUID id) {
        ByteBuffer b = ByteBuffer.allocate(18);
        b.put((byte) 0x01).put(uuid(id)).put((byte) 0);
        return b.array();
    }

    public static byte[] uuid(UUID u) {
        ByteBuffer b = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN);
        b.putLong(u.getMostSignificantBits()).putLong(u.getLeastSignificantBits());
        return b.array();
    }

    public static UUID tableId(String brand, String model) {
        return UUID.nameUUIDFromBytes(("remoteir:" + brand + "/" + model)
                .getBytes(StandardCharsets.UTF_8));
    }
}
