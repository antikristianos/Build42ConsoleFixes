package antikristianos.build42consolefixes;

import java.util.Map;
import java.util.WeakHashMap;
import zombie.characters.IsoGameCharacter;
import zombie.core.skinnedmodel.ModelManager.ModelSlot;
import zombie.core.skinnedmodel.model.ModelInstance;
import zombie.inventory.InventoryItem;
import zombie.inventory.types.HandWeapon;
import zombie.network.GameServer;

/** Model admission only. Native equipment, inventory and packet state are never changed. */
public final class SeatedEquipmentModels {
    private enum DriverHands { HIDDEN, RANGED_WHILE_AIMING }

    private static final Map<IsoGameCharacter, DriverHands> driverHands = new WeakHashMap<>();
    private static final ThreadLocal<ModelSlot> rangedHandSlot = new ThreadLocal<>();

    private SeatedEquipmentModels() { }

    public static boolean seated(IsoGameCharacter character) {
        return !GameServer.server && character != null && character.getVehicle() != null;
    }

    private static boolean ranged(InventoryItem item) {
        return item instanceof HandWeapon weapon && weapon.isRanged();
    }

    public static boolean driving(IsoGameCharacter character) {
        return seated(character) && character.getVehicle().getDriver() == character;
    }

    private static boolean updateDriverHands(IsoGameCharacter character) {
        if (!driving(character)) return driverHands.remove(character) != null;
        boolean aiming = (ranged(character.getPrimaryHandItem()) || ranged(character.getSecondaryHandItem()))
                && character.isAiming();
        DriverHands current = aiming ? DriverHands.RANGED_WHILE_AIMING : DriverHands.HIDDEN;
        return driverHands.put(character, current) != current;
    }

    public static void updateHandVisibility(IsoGameCharacter character) {
        if (seated(character) && updateDriverHands(character)) character.resetEquippedHandsModels();
    }

    public static boolean aimingWithEquippedWeapon(IsoGameCharacter character, InventoryItem item, String bone) {
        if (!ranged(item) || !character.isAiming()) return false;
        return "Bip01_Prop1".equals(bone) && item == character.getPrimaryHandItem()
                || "Bip01_Prop2".equals(bone) && item == character.getSecondaryHandItem();
    }

    public static ModelSlot beginRangedHandModel(ModelSlot slot) {
        ModelSlot previous = rangedHandSlot.get();
        rangedHandSlot.set(slot);
        return previous;
    }

    public static void endRangedHandModel(ModelSlot previous) {
        if (previous == null) rangedHandSlot.remove();
        else rangedHandSlot.set(previous);
    }

    public static boolean handProp(ModelSlot slot, String bone) {
        return driving(slot.character) && ("Bip01_Prop1".equals(bone) || "Bip01_Prop2".equals(bone))
                && rangedHandSlot.get() != slot;
    }

    public static boolean attachedItem(ModelInstance parent, String model, String attachment) {
        if (parent == null || model == null || attachment == null) return false;
        IsoGameCharacter character = parent.character;
        if (!seated(character)) return false;
        var attached = character.getAttachedItems();
        if (attached == null || attached.getGroup() == null) return false;
        for (int i = 0; i < attached.size(); i++) {
            var entry = attached.get(i);
            var item = entry.getItem();
            if (item == null) continue;
            var location = attached.getGroup().getLocation(entry.getLocation());
            if (location != null && attachment.equals(location.getAttachmentName())
                    && model.equals(item.getStaticModelException())) return true;
        }
        return false;
    }

    public static void vehicleChanged(IsoGameCharacter character, boolean wasSeated) {
        if (GameServer.server || character == null) return;
        boolean handsChanged = updateDriverHands(character);
        if (handsChanged || wasSeated != (character.getVehicle() != null)) {
            character.resetEquippedHandsModels();
        }
    }
}
