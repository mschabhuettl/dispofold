package app.dispofold.desktop;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/** Which edition of the desktop program runs and where its data really are (GET /api/desktop/info). */
final class Edition {

    private Edition() {
    }

    /**
     * {@code flatpak}; {@code store} (the marker with an empty first line on Windows, scripts/desktop/msix.ps1);
     * {@code packageManager} (any other marker: Chocolatey, AUR, Snap); {@code portable} (the PORTABLE marker of the
     * ZIP); {@code appimage} (the AppImage runtime sets APPIMAGE); else {@code installer}: the setup on Windows, deb or
     * rpm on Linux, the dmg on macOS, which have no marker.
     */
    static String of(boolean flatpak, Optional<String> packageManager, boolean windows, boolean portable,
            boolean appImage) {
        if (flatpak) {
            return "flatpak";
        }
        if (packageManager.isPresent()) {
            return packageManager.get().isEmpty() && windows ? "store" : "packageManager";
        }
        if (portable) {
            return "portable";
        }
        return appImage ? "appimage" : "installer";
    }

    /** Whether {@link #dataDir} found the package's own copy: Windows deletes it with the package (#90). */
    static boolean packageCopy(String edition, Path dataDir, Path programDir, Map<String, String> env) {
        return !dataDir(edition, dataDir, programDir, env).equals(dataDir);
    }

    /**
     * The folder the data really are in. Windows redirects the writes of a Store package below %LOCALAPPDATA% into
     * the package's own copy, {@code %LOCALAPPDATA%\Packages\<family name>\LocalCache\Local\...}, unless its manifest
     * turns that off (msix.ps1, variant U); the program sees the usual path either way, so the copy counts once it is
     * there. The family name is the program folder's name (the package's full name,
     * {@code Name_Version_Architecture_ResourceId_PublisherId}) without the middle parts.
     */
    static Path dataDir(String edition, Path dataDir, Path programDir, Map<String, String> env) {
        String local = env.get("LOCALAPPDATA");
        Path folder = programDir.getFileName();
        if (!edition.equals("store") || local == null || local.isBlank() || folder == null) {
            return dataDir;
        }
        Path base = Path.of(local);
        String[] parts = folder.toString().split("_");
        if (parts.length != 5 || !dataDir.startsWith(base)) {
            return dataDir;
        }
        Path copy = base.resolve("Packages").resolve(parts[0] + "_" + parts[4]).resolve("LocalCache").resolve("Local")
                .resolve(base.relativize(dataDir));
        return Files.isDirectory(copy) ? copy : dataDir;
    }
}
