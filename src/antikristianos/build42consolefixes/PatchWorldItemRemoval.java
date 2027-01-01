package antikristianos.build42consolefixes;

import me.zed_0xff.zombie_buddy.Patch;
import zombie.SandboxOptions;

@Patch(className = "zombie.iso.objects.IsoWorldInventoryObject", methodName = "isIgnoreRemoveSandbox",
        warmUp = true, strictMatch = true)
public final class PatchWorldItemRemoval {
    private PatchWorldItemRemoval() { }

    @Patch.OnExit
    public static void exit(@Patch.Return(readOnly = false) boolean ignored) {
        // IsoGridSquare.load also checks the type prefix when the timer is disabled.
        // Veto removal at its final guard without changing the saved per-item flag.
        if (!ignored && SandboxOptions.instance.hoursForWorldItemRemoval.getValue() == 0.0) {
            ignored = true;
        }
    }
}
