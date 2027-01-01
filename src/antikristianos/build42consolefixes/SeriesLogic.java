package antikristianos.build42consolefixes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Set;
import se.krka.kahlua.vm.KahluaTable;
import zombie.inventory.InventoryItem;
import zombie.inventory.types.InventoryContainer;
import zombie.scripting.entity.components.crafting.CraftRecipe;
import zombie.scripting.entity.components.crafting.InputScript;
import zombie.characters.IsoGameCharacter;
import zombie.entity.components.crafting.recipe.CraftRecipeManager;
import zombie.entity.components.crafting.recipe.HandcraftLogic;
import zombie.inventory.ItemContainer;
import zombie.iso.IsoObject;

/** Only constructed for the regular handcraft queue, never for a panel or server action. */
public final class SeriesLogic extends HandcraftLogic {
    private boolean executing;
    SeriesLogic(IsoGameCharacter player, IsoObject surface) {
        super(player, null, surface);
    }

    private boolean initializing, manual;
    int skippedCounts, skippedSelections, boundedInputs;

    void configure(boolean manual) { this.manual = manual; }

    int indexedPassesAvoided;

    // Pool only ordinary action data. Variable quantities and Lua hooks can retain
    // state across crafts. Neither restriction applies to the visual handoff.
    private static boolean reusable(CraftRecipe recipe) {
        if (recipe == null) return false;
        for (var call : CraftRecipe.LuaCall.values()) if (recipe.hasLuaCall(call)) return false;
        for (var slot : recipe.getInputs()) {
            if (slot.isVariableAmount() || slot.hasConsumeFromItem() || slot.hasCreateToItem()) return false;
        }
        return true;
    }

    static boolean stone(CraftRecipe recipe) {
        if (recipe == null || !"Make_Stone_Block_from_Stone".equals(recipe.getName())
                || recipe.getInputs().size() != 3 || recipe.getOutputs().size() != 1) return false;
        for (var call : CraftRecipe.LuaCall.values()) if (recipe.hasLuaCall(call)) return false;
        for (var slot : recipe.getInputs()) if (!single(slot)) return false;
        return true;
    }

    boolean recycle(IsoGameCharacter player, IsoObject target, CraftRecipe recipe, boolean hasManual) {
        if (executing || initializing || getPlayer() != player || getIsoObject() != target
                || recipe != getRecipe() || manual != hasManual || !reusable(recipe)
                || recipeData.getEatPercentage() != 0 || recipeData.getElapsedTime() != 0) return false;
        // reset() changes the craft mode to Automation. setRecipe(null) releases all
        // per-craft slot, consumption, output and mod-data caches in Handcraft mode.
        recipeData.setRecipe(null);
        manualInputAllowedItemTypes.clear();
        cachedCanPerformDirty = cachedRecipeInfosDirty = true;
        cachedPossibleCraftCount = 0;
        return true;
    }

    // Only the active action, after successful canPerform. Never shorten waiting
    // slots: a singleton in a pending action has reservation semantics in Vanilla.
    boolean compact(KahluaTable inputs) {
        if (!manual || inputs == null || !stone(getRecipe())) return false;
        var it = inputs.iterator();
        while (it.advance()) {
            if (!(it.getKey() instanceof Double key) || !(it.getValue() instanceof ArrayList<?> items)
                    || items.size() < 2 || !(getRecipe().getIOForIndex(key.intValue()) instanceof InputScript slot))
                continue;
            var selected = getManualInputsFor(slot, new ArrayList<>());
            if (selected.size() != 1 || !"Base.Stone2".equals(selected.get(0).getFullType())
                    || !items.contains(selected.get(0))) continue;
            // Retain a live reserve candidate in MP for the server's independent
            // selection. Never substitute a different material or a detached item.
            if (zombie.network.GameClient.client) {
                for (var candidate : items) {
                    if (candidate instanceof InventoryItem item && item != selected.get(0)
                            && item.getContainer() != null && "Base.Stone2".equals(item.getFullType())) {
                        selected.add(item);
                        break;
                    }
                }
            }
            if (selected.size() >= items.size()) return false;
            inputs.rawset(key, selected);
            return true;
        }
        return false;
    }

    @Override public void setRecipe(CraftRecipe recipe) {
        // A failed character check may still expose the initial simulated tools.
        // Test a minimal ordered subset, retry on the full inventory on any failure.
        if (manual && recipe != getRecipe() && stone(recipe) && getAllItems().size() >= 12) {
            setLastSelectedRecipe(recipe);
            recipeData.setRecipe(recipe);
            var minimal = new ArrayList<InventoryItem>(3);
            int found = 0;
            for (var item : allItems) {
                for (int i = 0; i < 3; i++) {
                    if ((found & (1 << i)) == 0 && recipe.getInputs().get(i).canUseItem(item, player)) {
                        minimal.add(item);
                        found |= 1 << i;
                        break;
                    }
                }
                if (found == 7) break;
            }
            if (found == 7 && recipeData.canConsumeInputs(sourceResources, minimal, true, true)) {
                indexedPassesAvoided++;
            } else {
                recipeData.canConsumeInputs(sourceResources, allItems, true, true);
            }
            inputItemNodeCollection.setRecipe(recipe);
            manualInputAllowedItemTypes.clear();
            triggerEvent("onRecipeChanged", recipe);
            triggerEvent("onRebuildInputItemNodes");
            return;
        }
        initializing = true;
        try { super.setRecipe(recipe); }
        finally { initializing = false; }
    }

    @Override public int getPossibleCraftCount(boolean refresh) {
        if (initializing && refresh) {
            skippedCounts++;
            return super.getPossibleCraftCount(false);
        }
        return super.getPossibleCraftCount(refresh);
    }

    @Override public void autoPopulateInputs() {
        // The script clears these slots immediately before assigning the explicit list.
        if (initializing && manual) { skippedSelections++; return; }
        super.autoPopulateInputs();
    }

    static boolean single(InputScript slot) {
        return !slot.isVariableAmount() && !slot.hasConsumeFromItem()
                && !slot.hasCreateToItem() && slot.getIntAmount() == 1 && slot.getIntMaxAmount() == 1;
    }

    @Override public boolean setManualInputsFor(InputScript slot, ArrayList<InventoryItem> candidates) {
        if (manual && isManualSelectInputs() && slot != null && candidates != null && candidates.size() > 1 && single(slot)
                && getRecipe() != null && getRecipe().containsIO(slot)) {
            var data = getRecipeData().getDataForInputScript(slot);
            if (data != null && data.getInputItemCount() == 0) {
                for (var item : candidates) {
                    if (item == null || item.getContainer() == null && (item.getWorldItem() == null
                            || item.getWorldItem().getWorldObjectIndex() == -1)) continue;
                    if (getRecipeData().containsInputItem(item)) continue;
                    if (slot.getRelativeScale(item.getFullType()) != 1f
                            || !slot.isItemCount() && item.getCurrentUses() != 1) break;
                    // Reuse the game's own acceptance and maximum tests. Reject stale entries
                    // and try the next candidate, in the same order as the generic method.
                    if (data.addInputItem(item)) {
                        if (data.isInputItemsSatisifiedToMaximum()) {
                            boundedInputs++;
                            return true;
                        }
                        break;
                    }
                }
            }
        }
        return super.setManualInputsFor(slot, candidates);
    }

    /** Snapshot lasts for one start. Preserve depth-first, first-ID-wins semantics. */
    static boolean resolve(ItemContainer root, KahluaTable inputs) {
        if (root == null || inputs == null) return false;
        int slots = 0;
        var it = inputs.iterator();
        while (it.advance()) {
            if (!(it.getValue() instanceof ArrayList<?> items)) return false;
            slots += items.size();
            for (var item : items) if (!(item instanceof InventoryItem)) return false;
        }
        if (slots < 4) return false;
        var index = new HashMap<Integer, InventoryItem>();
        index(root, index, Collections.newSetFromMap(new IdentityHashMap<>()));
        it = inputs.iterator();
        while (it.advance()) {
            @SuppressWarnings("unchecked")
            var items = (ArrayList<InventoryItem>) it.getValue();
            for (int i = 0; i < items.size(); i++) {
                var old = items.get(i);
                var current = index.get(old.getID());
                if (current != null && old != current) items.set(i, current);
            }
        }
        return true;
    }

    private static void index(ItemContainer root, HashMap<Integer, InventoryItem> byId, Set<ItemContainer> seen) {
        if (!seen.add(root)) return;
        for (var item : root.getItems()) {
            byId.putIfAbsent(item.getID(), item);
            if (item instanceof InventoryContainer bag && bag.getItemContainer() != null)
                index(bag.getItemContainer(), byId, seen);
        }
    }

    @Override public boolean performCurrentRecipe() {
        executing = true;
        try { return super.performCurrentRecipe(); }
        finally { executing = false; }
    }

    @Override public boolean updateFloorContainer(ArrayList<ItemContainer> sources) {
        // Only performCurrentRecipe drops the change flag. Preserve the authoritative
        // access check and the original square and object traversal order.
        if (!executing || sources != getContainers()) return super.updateFloorContainer(sources);
        syncFloor(sources);
        return false;
    }

    void syncFloor(ArrayList<ItemContainer> sources) {
        var here = getPlayer().getCurrentSquare();
        if (here != null) {
            ItemContainer floor = null;
            for (var c : sources) {
                if ("floor".equals(c.getType())) {
                    floor = c;
                    floor.clear();
                    break;
                }
            }
            for (int x = here.getX()-1; x <= here.getX()+1; x++) {
                for (int y = here.getY()-1; y <= here.getY()+1; y++) {
                    var square = here.getCell().getGridSquare(x, y, here.getZ());
                    if (square == null) continue;
                    for (var world : square.getWorldObjects()) {
                        if (world == null || world.getItem() == null) continue;
                        if (floor == null) {
                            floor = new ItemContainer("floor", here, null);
                            sources.add(floor);
                        }
                        floor.getItems().add(world.getItem());
                    }
                }
            }
        }
        CraftRecipeManager.getAllItemsFromContainers(sources, getAllItems());
    }
}
