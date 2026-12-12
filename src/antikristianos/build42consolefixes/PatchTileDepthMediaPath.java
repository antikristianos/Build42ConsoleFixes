package antikristianos.build42consolefixes;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "zombie.tileDepth.TileDepthTextures", methodName = "<init>",
        warmUp = true, strictMatch = true)
public final class PatchTileDepthMediaPath {
    private PatchTileDepthMediaPath() { }

    @Patch.OnEnter
    public static void enter(@Patch.Argument(0) String modId,
            @Patch.Argument(value = 1, readOnly = false) String mediaPath) {
        mediaPath = TileDepthMediaPath.align(modId, mediaPath);
    }
}
