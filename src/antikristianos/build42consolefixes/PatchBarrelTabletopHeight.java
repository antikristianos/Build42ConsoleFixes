package antikristianos.build42consolefixes;

import java.util.List;
import me.zed_0xff.zombie_buddy.Patch;
import zombie.iso.IsoGridSquare;
import zombie.iso.IsoObject;
import zombie.iso.objects.IsoWorldInventoryObject;
import zombie.iso.sprite.IsoSprite;

@Patch(className = "zombie.iso.IsoGridSquare", methodName = "FixStackableObjects",
        warmUp = true, strictMatch = true)
public final class PatchBarrelTabletopHeight {
    private static final String UPRIGHT_BARREL = "location_business_distillery_01_8";
    // The lid is 71 pixels above the floor-aligned tabletop anchor in Tiles2x.
    // IsoObject.render shifts the sprite by two pixels per offset unit.
    private static final float TABLETOP_LIFT = 35.5f;

    private PatchBarrelTabletopHeight() { }

    @Patch.OnExit
    public static void afterStacking(@Patch.This IsoGridSquare square) {
        List<IsoObject> objects = square.getObjects();
        IsoObject barrel = null;
        // Vanilla only uses surfaces that precede the decoration in the object list.
        for (int i = 0, size = objects.size(); i < size; i++) {
            IsoObject object = objects.get(i);
            IsoSprite sprite = object.getSprite();
            if (sprite == null || object instanceof IsoWorldInventoryObject) {
                continue;
            }
            if (object.isTableSurface()) {
                return;
            }
            if (UPRIGHT_BARREL.equals(sprite.getName())) {
                barrel = object;
            } else if (barrel != null && object.isTableTopObject()) {
                float floorOffset = -object.getSurfaceNormalOffset();
                if (object.getRenderYOffset() == floorOffset) {
                    object.setRenderYOffset(barrel.getRenderYOffset() + TABLETOP_LIFT + floorOffset);
                }
            }
        }
    }
}
