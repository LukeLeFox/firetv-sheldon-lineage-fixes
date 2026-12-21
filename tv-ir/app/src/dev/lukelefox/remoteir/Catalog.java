package dev.lukelefox.remoteir;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPInputStream;

/** TV code catalog built from Flipper-IRDB by tools/build_catalog.py. */
public final class Catalog {

    public static final String UPDATE_URL =
            "https://github.com/LukeLeFox/firetv-sheldon-lineage-fixes/releases/download/tv-ir-catalog/catalog.json.gz";
    private static final String FILE = "catalog.json.gz";
    /** gzip data too; not named .gz because aapt would unpack it */
    private static final String ASSET = "catalog.dat";

    public static final class Profile {
        public final String brand, model, protocols;
        public final JSONObject buttons;

        Profile(String brand, JSONObject p) {
            this.brand = brand;
            this.model = p.optString("n");
            this.protocols = p.optString("s");
            this.buttons = p.optJSONObject("b");
        }

        public UUID id() { return IrTable.tableId(brand, model); }

        public boolean has(IrTable.Key k) { return buttons.has(k.id); }

        public IrTable.Signal signal(IrTable.Key k) {
            JSONArray b = buttons.optJSONArray(k.id);
            if (b == null) return null;
            JSONArray t = b.optJSONArray(2);
            int[] v = new int[t.length()];
            for (int i = 0; i < v.length; i++) v[i] = t.optInt(i, 1);
            return new IrTable.Signal(k, b.optInt(0, 38000), b.optInt(1, 33), v);
        }

        /** Table with every button this profile has, in the remote's order. */
        public byte[] table() {
            List<IrTable.Signal> s = new ArrayList<>();
            for (IrTable.Key k : IrTable.Key.values()) if (has(k)) s.add(signal(k));
            return IrTable.table(s);
        }
    }

    public static final class Brand {
        public final String name;
        public final List<Profile> profiles = new ArrayList<>();
        Brand(String n) { name = n; }
        @Override public String toString() { return name + "  (" + profiles.size() + ")"; }
    }

    public final List<Brand> brands = new ArrayList<>();
    public String generated = "", commit = "";
    public int count;
    public boolean fromUpdate;

    private Catalog() {}

    public static Catalog load(Context c) throws Exception {
        File f = new File(c.getFilesDir(), FILE);
        if (f.isFile()) {
            try (InputStream in = new FileInputStream(f)) {
                Catalog cat = parse(readGz(in));
                cat.fromUpdate = true;
                return cat;
            } catch (Exception broken) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        try (InputStream in = c.getAssets().open(ASSET)) {
            return parse(readGz(in));
        }
    }

    static Catalog parse(byte[] json) throws Exception {
        JSONObject o = new JSONObject(new String(json, StandardCharsets.UTF_8));
        if (o.optInt("format") != 1) throw new IOException("unknown catalog format");
        Catalog c = new Catalog();
        c.generated = o.optString("generated");
        c.commit = o.optJSONObject("source") != null ? o.getJSONObject("source").optString("commit") : "";
        JSONArray bs = o.getJSONArray("brands");
        for (int i = 0; i < bs.length(); i++) {
            JSONObject b = bs.getJSONObject(i);
            Brand br = new Brand(b.getString("n"));
            JSONArray ps = b.getJSONArray("p");
            for (int j = 0; j < ps.length(); j++) br.profiles.add(new Profile(br.name, ps.getJSONObject(j)));
            if (!br.profiles.isEmpty()) c.brands.add(br);
            c.count += br.profiles.size();
        }
        if (c.count == 0) throw new IOException("empty catalog");
        return c;
    }

    public Profile find(UUID id) {
        if (id == null) return null;
        for (Brand b : brands) for (Profile p : b.profiles) if (p.id().equals(id)) return p;
        return null;
    }

    /** Downloads the latest catalog; keeps the old one if anything is wrong. Blocking. */
    public static Catalog update(Context c) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(UPDATE_URL).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setInstanceFollowRedirects(true);
        byte[] gz;
        try {
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            gz = readAll(h.getInputStream(), 8 << 20);
        } finally {
            h.disconnect();
        }
        Catalog cat = parse(readGz(new java.io.ByteArrayInputStream(gz)));
        File dst = new File(c.getFilesDir(), FILE);
        File tmp = new File(c.getFilesDir(), FILE + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write(gz);
        }
        if (!tmp.renameTo(dst)) throw new IOException("cannot save catalog");
        cat.fromUpdate = true;
        return cat;
    }

    private static byte[] readGz(InputStream in) throws IOException {
        return readAll(new GZIPInputStream(in), 32 << 20);
    }

    private static byte[] readAll(InputStream in, int max) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            o.write(buf, 0, n);
            if (o.size() > max) throw new IOException("file too large");
        }
        return o.toByteArray();
    }
}
