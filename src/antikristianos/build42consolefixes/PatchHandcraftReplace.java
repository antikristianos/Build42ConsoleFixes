package antikristianos.build42consolefixes;

import me.zed_0xff.zombie_buddy.Patch;
import zombie.inventory.InventoryItem;
import zombie.inventory.ItemContainer;

@Patch(className = "zombie.network.GameServer", methodName = "sendReplaceItemInContainer",
        warmUp = true, strictMatch = true)
public final class PatchHandcraftReplace {
    private PatchHandcraftReplace() {}
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) ItemContainer inv, @Patch.Argument(1) InventoryItem item,
            @Patch.Argument(2) InventoryItem replacement) {
        return PatchHandcraftOutput.combine(inv, item, replacement);
    }
}
