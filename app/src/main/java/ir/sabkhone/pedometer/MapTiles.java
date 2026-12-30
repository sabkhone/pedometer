package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Shared OpenStreetMap tile cache (© OpenStreetMap contributors,
 *  https://www.openstreetmap.org/copyright) for the full map, the
 *  route-card thumbnail and the share card (v0.1.65). Before this,
 *  only the full map had tiles: the card drew the route shape on a
 *  blank box — «شکل رو میکشه ولی نه روی نقشه». Tiles are fetched on
 *  demand for the viewed route only (no bulk prefetch) and cached
 *  on-device under files/tiles/z/x/y.png, so a viewed route works
 *  offline later. One cache for every surface, so the thumbnail,
 *  full map and share image show the same streets at the same
 *  scale through Route.MapViewport. */
public final class MapTiles {
    private MapTiles() {}

    private static final Map<String, Bitmap> CACHE = new HashMap<>();
    private static final Set<String> FETCHING = new HashSet<>();

    public static File tileFile(Context c, int z, int x, int y) {
        File dir = new File(c.getFilesDir(), "tiles/" + z + "/" + x);
        return new File(dir, y + ".png");
    }

    /** Cached tile only (synchronous, no network) — share-card
     *  rendering must never block on the network. Null if absent. */
    public static synchronized Bitmap cached(Context c, int z, int x, int y) {
        String key = z + "/" + x + "/" + y;
        if (CACHE.containsKey(key)) return CACHE.get(key);
        File f = tileFile(c, z, x, y);
        Bitmap b = f.exists() ? BitmapFactory.decodeFile(f.getAbsolutePath())
                : null;
        if (b != null) CACHE.put(key, b);
        return b;
    }

    /** Tile from cache, fetching in the background when missing and
     *  running onReady (on the caller's thread via post) once it
     *  lands. Null while loading / offline: caller draws the route
     *  schematically, never blank. */
    public static Bitmap tile(Context c, int z, int x, int y,
                              Runnable onReady) {
        Bitmap b = cached(c, z, x, y);
        if (b != null) return b;
        String key = z + "/" + x + "/" + y;
        synchronized (MapTiles.class) {
            if (FETCHING.contains(key)) return null;
            FETCHING.add(key);
        }
        File f = tileFile(c, z, x, y);
        new Thread(() -> {
            // Try each tile source in turn (v0.1.71): a single
            // unreachable tile host must not leave a blank map.
            for (String u : Route.tileUrls(z, x, y)) {
                try {
                    HttpURLConnection conn = (HttpURLConnection)
                            new URL(u).openConnection();
                    conn.setConnectTimeout(5000);
                    conn.setReadTimeout(5000);
                    conn.setRequestProperty("User-Agent",
                            "sabkhone-pedometer/0.1.71 (Android; "
                                    + "github.com/sabkhone/pedometer)");
                    if (conn.getResponseCode() == 200) {
                        f.getParentFile().mkdirs();
                        try (InputStream in = conn.getInputStream();
                             FileOutputStream out =
                                     new FileOutputStream(f)) {
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) > 0)
                                out.write(buf, 0, n);
                        }
                        if (f.length() > 0) {
                            synchronized (MapTiles.class) {
                                CACHE.remove(key);
                            }
                            if (onReady != null) onReady.run();
                            break;
                        }
                    }
                } catch (Exception ignored) { /* next source */ }
            }
            synchronized (MapTiles.class) { FETCHING.remove(key); }
        }).start();
        return null;
    }
}
