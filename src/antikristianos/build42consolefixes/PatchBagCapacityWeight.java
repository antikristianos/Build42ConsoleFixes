package antikristianos.build42consolefixes;

import me.zed_0xff.zombie_buddy.Patch;
import zombie.inventory.ItemContainer;

@Patch(className = "zombie.inventory.ItemContainer", methodName = "getCapacityWeight",
        warmUp = true, strictMatch = true)
public final class PatchBagCapacityWeight {
    private PatchBagCapacityWeight() { }

    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.This ItemContainer target,
            @Patch.Local("bagPass") BagTransferWeight pass) {
        pass = BagTransferWeight.current(target);
        return pass != null && pass.ready();
    }

    @Patch.OnExit
    public static void exit(@Patch.Local("bagPass") BagTransferWeight pass,
            @Patch.Return(readOnly = false) float result) {
        if (pass != null) result = pass.readOrRemember(result);
    }
}
