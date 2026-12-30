package antikristianos.build42consolefixes;

import me.zed_0xff.zombie_buddy.Patch;
import zombie.entity.components.crafting.recipe.HandcraftLogic;
import zombie.inventory.InventoryItem;
import zombie.scripting.entity.components.crafting.CraftRecipe;

@Patch(className = "zombie.entity.components.crafting.recipe.HandcraftLogic",
        methodName = "setRecipeFromContextClick", warmUp = true, strictMatch = true)
public final class PatchContextRecipeInputs {
    private PatchContextRecipeInputs() { }

    @Patch.OnExit
    public static void exit(@Patch.This HandcraftLogic logic, @Patch.Argument(0) CraftRecipe recipe,
            @Patch.Argument(1) InventoryItem clicked) {
        ContextRecipeInputs.retry(logic, recipe, clicked);
    }
}
