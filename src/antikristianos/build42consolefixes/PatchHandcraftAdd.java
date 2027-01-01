package antikristianos.build42consolefixes;

import me.zed_0xff.zombie_buddy.Patch;
import zombie.inventory.InventoryItem;
import zombie.inventory.ItemContainer;

@Patch(className = "zombie.Lua.LuaManager$GlobalObject", methodName = "sendAddItemToContainer",
        warmUp = true, strictMatch = true)
public final class PatchHandcraftAdd {
    private PatchHandcraftAdd() {}
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) ItemContainer inv, @Patch.Argument(1) InventoryItem item) {
        return PatchHandcraftOutput.defer(inv, item);
    }
}
