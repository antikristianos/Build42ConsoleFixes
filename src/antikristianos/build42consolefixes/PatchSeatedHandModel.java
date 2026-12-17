package antikristianos.build42consolefixes;

import me.zed_0xff.zombie_buddy.Patch;
import zombie.characters.IsoGameCharacter;
import zombie.core.skinnedmodel.ModelManager.ModelSlot;
import zombie.inventory.InventoryItem;
import zombie.scripting.objects.ItemReplacement;

@Patch(className = "zombie.core.skinnedmodel.ModelManager", methodName = "addEquippedModelInstance",
        warmUp = true, strictMatch = true)
public final class PatchSeatedHandModel {
    private PatchSeatedHandModel() { }

    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) IsoGameCharacter character,
            @Patch.Argument(1) ModelSlot slot, @Patch.Argument(2) InventoryItem item,
            @Patch.Argument(3) String bone, @Patch.Argument(4) ItemReplacement replacement,
            @Patch.Argument(5) boolean override,
            @Patch.Local("seatedRangedModel") boolean rangedModel,
            @Patch.Local("previousRangedHandSlot") ModelSlot previousSlot) {
        if (!SeatedEquipmentModels.driving(character)) return false;
        rangedModel = SeatedEquipmentModels.aimingWithEquippedWeapon(character, item, bone);
        if (!rangedModel) return true;
        // The native weapon build uses the same addStatic overload as timed-action props.
        previousSlot = SeatedEquipmentModels.beginRangedHandModel(slot);
        return false;
    }

    @Patch.OnExit(onThrowable = Throwable.class)
    public static void exit(@Patch.Local("seatedRangedModel") boolean rangedModel,
            @Patch.Local("previousRangedHandSlot") ModelSlot previousSlot) {
        if (rangedModel) SeatedEquipmentModels.endRangedHandModel(previousSlot);
    }
}
