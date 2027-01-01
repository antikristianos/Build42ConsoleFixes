package antikristianos.build42consolefixes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import se.krka.kahlua.vm.KahluaTable;
import zombie.characters.IsoPlayer;
import zombie.inventory.InventoryItem;
import zombie.inventory.types.Food;
import zombie.scripting.objects.ItemTag;
import zombie.scripting.objects.ItemType;

/** Check the whole displayed inventory before replacing two collapsed stacks. */
final class HandcraftStacks {
    private HandcraftStacks() {}

    static boolean update(KahluaTable pane, IsoPlayer player) {
        if (pane.rawget("inventory") != player.getInventory()
                || !(pane.rawget("itemindex") instanceof KahluaTable rows)
                || !(pane.rawget("selected") instanceof KahluaTable selection) || !selection.isEmpty()
                || !(pane.rawget("collapsed") instanceof KahluaTable collapsed)
                || !Boolean.FALSE.equals(pane.rawget("_cleanUIBuiltWeightValues"))) return false;
        var hot = Collections.newSetFromMap(new IdentityHashMap<InventoryItem, Boolean>());
        if (pane.rawget("hotbar") instanceof KahluaTable bar && bar.rawget("attachedItems") instanceof KahluaTable attached) {
            var it = attached.iterator();
            while (it.advance()) if (it.getValue() instanceof InventoryItem item) hot.add(item);
        }
        var counts = new IdentityHashMap<KahluaTable, Integer>();
        var stones = new ArrayList<InventoryItem>();
        var blocks = new ArrayList<InventoryItem>();
        KahluaTable before = null, after = null;
        for (var item : player.getInventory().getItems()) {
            if (item.isHidden()) continue;
            if (item instanceof Food food && food.getHerbalistType() != null && !food.getHerbalistType().isEmpty())
                return false;
            boolean equipped = player.getPrimaryHandItem() == item || player.getSecondaryHandItem() == item
                    || player.getWornItems().contains(item);
            String key = item.getName(player);
            if (equipped) key = "equipped:" + key;
            else if (item.isItemType(ItemType.KEY_RING) || item.hasTag(ItemTag.KEY_RING)) key = "keyring:" + key;
            else if (hot.contains(item)) key = "hotbar:" + key;
            if (!(rows.rawget(key) instanceof KahluaTable row) || !key.equals(row.rawget("name"))
                    || row.rawget("invPanel") != pane || !(row.rawget("items") instanceof KahluaTable items)
                    || !(row.rawget("cleanUIFirstActualIndex") instanceof Double index)
                    || hot.contains(item) != Boolean.TRUE.equals(row.rawget("inHotbar"))) return false;
            int n = counts.merge(row, 1, Integer::sum);
            boolean rock = "Base.Stone2".equals(item.getFullType());
            if (!rock && !"Base.StoneBlock".equals(item.getFullType())) {
                if (items.rawget(index.intValue() + n - 1) != item) return false;
                continue;
            }
            if (Boolean.TRUE.equals(row.rawget("equipped")) || index != 2 || n >= 200
                    || Boolean.FALSE.equals(collapsed.rawget(key)) || item.isFavorite()
                    || !(row.rawget("firstItem") instanceof InventoryItem first)
                    || !item.getFullType().equals(first.getFullType())) return false;
            if (rock) {
                if (before != null && row != before) return false;
                before = row;
                stones.add(item);
            } else {
                if (after != null && row != after) return false;
                after = row;
                blocks.add(item);
            }
        }
        if (before == null || after == null || before == after
                || counts.get(before) != stones.size() || counts.get(after) != blocks.size()) return false;
        var it = rows.iterator();
        while (it.advance()) {
            if (!(it.getValue() instanceof KahluaTable row) || !(row.rawget("realCount") instanceof Double count)
                    || !counts.containsKey(row)) return false;
            int change = row == before ? -1 : row == after ? 1 : 0;
            if (counts.get(row) != count + change) return false;
        }
        if (!sameExceptOne(before, stones, true) || !sameExceptOne(after, blocks, false)) return false;
        commit(before, stones);
        commit(after, blocks);
        return true;
    }

    private static boolean sameExceptOne(KahluaTable row, ArrayList<InventoryItem> live, boolean removed) {
        var items = (KahluaTable)row.rawget("items");
        int oldSize = live.size() + (removed ? 1 : -1);
        if (oldSize < 1 || oldSize >= 200 || items.len() != oldSize + 1) return false;
        boolean skipped = false;
        for (int i = 0, j = 0; i < oldSize && j < live.size();) {
            if (items.rawget(i + 2) == live.get(j)) { i++; j++; }
            else if (skipped) return false;
            else { skipped = true; if (removed) i++; else j++; }
        }
        return true;
    }

    private static void commit(KahluaTable row, ArrayList<InventoryItem> live) {
        KahluaTable items = (KahluaTable)row.rawget("items");
        int n = live.size();
        var first = live.get(0);
        items.rawset(1, first);
        for (int i = 0; i < n; i++) items.rawset(i + 2, live.get(i));
        items.rawset(n + 2, null);
        row.rawset("realCount", (double)n);
        row.rawset("count", (double)n + 1);
        row.rawset("firstItem", first);
        row.rawset("cleanUIDisplayItem", first);
        row.rawset("cleanUIStackCountSuffix", " (" + n + ")");
        row.rawset("cleanUITooltipWeightKnown", false);
        row.rawset("cleanUITooltipWeight", null);
    }
}
