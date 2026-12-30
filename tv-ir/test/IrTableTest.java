import dev.lukelefox.remoteir.IrTable;
import dev.lukelefox.remoteir.IrTable.Key;
import dev.lukelefox.remoteir.IrTable.Signal;
import java.util.*;

/**
 * Builds the LG table (NEC address 0x04) and compares it with the SHA-256 of a
 * 750-byte table that was pushed to a real remote and drove an LG 22LD358-ZA.
 *   javac -d build/test app/src/dev/lukelefox/remoteir/IrTable.java test/IrTableTest.java
 *   java -cp build/test IrTableTest
 */
public class IrTableTest {
    // LG NEC address 0x04: Power 0x08, Vol+ 0x02, Vol- 0x03, Mute 0x09
    static int[] nec(int addr, int cmd) {
        int[] v = new int[68]; int k = 0;
        v[k++] = 900; v[k++] = 450;
        int[] bytes = {addr, ~addr & 0xFF, cmd, ~cmd & 0xFF};
        for (int b : bytes) for (int i = 0; i < 8; i++) { v[k++] = 56; v[k++] = ((b >> i) & 1) == 1 ? 169 : 56; }
        v[k++] = 56; v[k++] = 4000;
        return v;
    }
    static final String REF_SHA256 = "92d62abdc094a55c2828db837cfa995ea1526b76fb4440ca5885f6650af06406";

    public static void main(String[] a) throws Exception {
        List<Signal> s = new ArrayList<>();
        s.add(new Signal(Key.POWER, 38000, 33, nec(4, 0x08)));
        s.add(new Signal(Key.VOLUME_UP, 38000, 33, nec(4, 0x02)));
        s.add(new Signal(Key.VOLUME_DOWN, 38000, 33, nec(4, 0x03)));
        s.add(new Signal(Key.MUTE, 38000, 33, nec(4, 0x09)));
        byte[] mine = IrTable.table(s);
        String sha = hex(java.security.MessageDigest.getInstance("SHA-256").digest(mine));
        boolean ok = mine.length == 750 && sha.equals(REF_SHA256);
        System.out.println("length=" + mine.length + " sha256=" + sha + (ok ? " OK" : " MISMATCH"));
        UUID id = UUID.fromString("5f61e7bf-7bc7-5d3f-9abd-727ba38409b5");
        System.out.printf("announce=%s%nactivate=%s%n", hex(IrTable.announce(id, mine.length)), hex(IrTable.activate(id)));
        byte[] none = {}, done = {2}, other = {3};
        boolean blast = IrTable.blastResult(none, false) == IrTable.BLAST_WAIT
                && IrTable.blastResult(other, false) == IrTable.BLAST_WAIT
                && IrTable.blastResult(done, false) == IrTable.BLAST_CONFIRMED
                && IrTable.blastResult(done, true) == IrTable.BLAST_CONFIRMED
                && IrTable.blastResult(none, true) == IrTable.BLAST_UNCONFIRMED
                && IrTable.blastResult(other, true) == IrTable.BLAST_FAILED;
        System.out.println("blast results " + (blast ? "OK" : "MISMATCH"));
        if (!ok || !blast) System.exit(1);
    }
    static String hex(byte[] b) { StringBuilder sb = new StringBuilder(); for (byte x : b) sb.append(String.format("%02x", x)); return sb.toString(); }
}
