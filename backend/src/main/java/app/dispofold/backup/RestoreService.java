package app.dispofold.backup;

import java.io.InputStream;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

/** Restores a full backup (docs/datenformat.md, "Vollsicherung"). */
@ApplicationScoped
public class RestoreService {

    /** Tests only: runs after the real tables are emptied and before the restored rows are in. */
    static volatile Runnable failpoint;

    public Map<String, Object> restore(String passwordHeader, InputStream body) {
        throw new UnsupportedOperationException("S1b");
    }
}
