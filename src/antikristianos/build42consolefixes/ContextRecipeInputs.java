package antikristianos.build42consolefixes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import zombie.entity.components.crafting.recipe.HandcraftLogic;
import zombie.entity.components.resources.ResourceType;
import zombie.inventory.InventoryItem;
import zombie.network.GameServer;
import zombie.scripting.entity.components.crafting.CraftRecipe;
import zombie.scripting.entity.components.crafting.InputScript;

/** Retry a partial, exclusive auto-selection without replacing the item the user clicked. */
public final class ContextRecipeInputs {
    private ContextRecipeInputs() { }

    public static void retry(HandcraftLogic logic, CraftRecipe recipe, InventoryItem clicked) {
        if (GameServer.server || clicked == null || recipe == null) return;
        var data = logic.getRecipeData();
        if (data == null || data.getRecipe() != recipe) return;

        // setRecipeFromContextClick ends with canConsumeInputs. Vanilla can stop on the
        // first failed input, so later slots may have no current result.
        var inputs = recipe.getInputs();
        for (int i = 0; i < inputs.size(); i++) {
            var slot = inputs.get(i);
            var selection = data.getDataForInputScript(slot);
            if (selection == null) return;
            if (selection.isCachedCanConsume()) continue;
            if (slot.getResourceType() == ResourceType.Item && slot.isExclusive()
                    && selection.getInputItemCount() > 0 && !selection.isInputItemsSatisfied()
                    && data.containsInputItem(clicked)) {
                retryAlternatives(logic, slot, clicked);
            }
            return;
        }
    }

    private static void retryAlternatives(HandcraftLogic logic, InputScript slot, InventoryItem clicked) {
        var original = logic.getManualInputsFor(slot, new ArrayList<>());
        if (original.isEmpty() || original.contains(clicked)) return;
        var allowed = slot.getPossibleInputItems();
        if (allowed == null || allowed.size() < 2) return;
        String partialType = original.get(0).getFullType();
        var data = logic.getRecipeData();
        var alternatives = new LinkedHashMap<String, ArrayList<InventoryItem>>();
        for (var item : logic.getAllItems()) {
            if (!allowed.contains(item.getScriptItem())
                    || partialType.equals(item.getFullType()) || data.containsInputItem(item)) continue;
            alternatives.computeIfAbsent(item.getFullType(), type -> new ArrayList<>()).add(item);
        }

        // Let the game enforce item eligibility, uses, type-specific quantities and output rules.
        boolean changed = false;
        boolean accepted = false;
        try {
            for (var group : alternatives.values()) {
                var first = group.get(0);
                if (!slot.isUsesPartialItem(first.getScriptItem())
                        && group.size() < slot.getIntAmount(first.getFullType())) continue;
                changed = true;
                if (logic.setManualInputsFor(slot, group) && data.containsInputItem(clicked)
                        && logic.canPerformCurrentRecipe()) {
                    accepted = true;
                    return;
                }
            }
        } finally {
            if (changed && !accepted) {
                logic.setManualInputsFor(slot, original);
                logic.canPerformCurrentRecipe();
            }
        }
    }
}
