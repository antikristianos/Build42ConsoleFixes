package antikristianos.build42consolefixes;

import me.zed_0xff.zombie_buddy.Patch;
import zombie.characters.IsoPlayer;

@Patch(className = "zombie.characters.IsoPlayer", methodName = "updateInternal2",
        warmUp = true, strictMatch = true)
public final class PatchSeatedHandVisibilityUpdate {
    private PatchSeatedHandVisibilityUpdate() { }

    @Patch.OnExit
    public static void exit(@Patch.This IsoPlayer player, @Patch.Return boolean updated) {
        // Read the settled seat and local or replicated aim state after the native player update.
        SeatedEquipmentModels.updateHandVisibility(player);
    }
}
