package antikristianos.build42consolefixes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import zombie.gameStates.ChooseGameInfo;

/** Keeps the new tile-depth reader on the same declared mod path as its prefix allow-list. */
public final class TileDepthMediaPath {
    private TileDepthMediaPath() { }

    public static String align(String modId, String mediaPath) {
        if (modId == null || mediaPath == null) return mediaPath;
        ChooseGameInfo.Mod mod = ChooseGameInfo.getModDetails(modId);
        if (mod == null || mod.getCommonDir() == null) return mediaPath;
        try {
            Path original = Path.of(mediaPath);
            Path declared = Path.of(mod.getCommonDir(), "media").toAbsolutePath().normalize();
            if (!original.equals(declared) && Files.isDirectory(declared)
                    && Files.isSameFile(original, declared)) return declared.toString();
        } catch (IOException | SecurityException | IllegalArgumentException ignored) {
            // Unrelated, missing or inaccessible paths retain Vanilla's validation and failure.
        }
        return mediaPath;
    }
}
