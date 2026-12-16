package app.dispofold.backup;

import java.util.Map;

/** A backup that cannot be written or read: {@code code} is the error code (backup.*), {@code params} its params. */
public class BackupException extends Exception {

    private final String code;
    private final Map<String, Object> params;

    public BackupException(String code, Map<String, Object> params, String message) {
        super(message);
        this.code = code;
        this.params = params;
    }

    public BackupException(String code, String message) {
        this(code, Map.of(), message);
    }

    public String code() {
        return code;
    }

    public Map<String, Object> params() {
        return params;
    }
}
