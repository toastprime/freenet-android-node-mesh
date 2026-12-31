package win.freecushion.meshnative;

import android.content.Context;
import android.os.SystemClock;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Owns the app-private route file read by the separately spawned native core. */
final class LiveMeshRoutePublisher {
    private final File path;
    private final AtomicFile file;
    private long revision;
    private long lastWrite = -1;
    private List<MeshRegistry.Link> lastLinks = Collections.emptyList();

    LiveMeshRoutePublisher(Context context) throws IOException {
        File root = new File(context.getFilesDir(), "freenet/prebuilt");
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Private route directory unavailable");
        path = new File(root, "local-mesh.routes");
        file = new AtomicFile(path);
        try { revision = Math.max(0, LiveMeshSnapshot.revision(readBounded())); }
        catch (FileNotFoundException e) { revision = 0; }
        // Revive no stale route after an Android process restart. Preserve the
        // revision floor in case an orphan native child has not exited yet.
        publish(Collections.emptyList());
    }

    File path() { return path; }

    synchronized void publish(List<MeshRegistry.Link> links) throws IOException {
        long now = SystemClock.elapsedRealtime();
        if (path.isFile() && lastWrite >= 0 && links.equals(lastLinks) && now - lastWrite < LiveMeshSnapshot.RENEW_MS) return;
        long next = Math.addExact(revision, 1);
        byte[] bytes = LiveMeshSnapshot.encode(next, links);
        revision = next; // Never reuse a revision after a potentially committed rename.
        FileOutputStream stream = null;
        try {
            stream = file.startWrite();
            stream.write(bytes);
            file.finishWrite(stream);
            stream = null;
            if (!Arrays.equals(bytes, readBounded())) throw new IOException("Mesh snapshot commit did not verify");
            lastLinks = new ArrayList<>(links);
            lastWrite = now;
        } catch (IOException | RuntimeException e) {
            if (stream != null) file.failWrite(stream);
            throw new IOException("Could not publish private mesh routes", e);
        }
    }

    private byte[] readBounded() throws IOException {
        try (FileInputStream in = file.openRead()) {
            byte[] buffer = new byte[LiveMeshSnapshot.MAX_BYTES + 1];
            int used = 0, n;
            while (used < buffer.length && (n = in.read(buffer, used, buffer.length - used)) > 0) used += n;
            if (used > LiveMeshSnapshot.MAX_BYTES) throw new IOException("Invalid oversized route file");
            return Arrays.copyOf(buffer, used);
        }
    }
}
