package antikristianos.build42consolefixes;

import java.util.ArrayList;
import java.util.List;
import me.zed_0xff.zombie_buddy.Patch;
import se.krka.kahlua.vm.KahluaTable;
import zombie.characters.IsoPlayer;
import zombie.core.NetTimedAction;
import zombie.entity.components.crafting.recipe.HandcraftLogic;
import zombie.inventory.InventoryItem;
import zombie.inventory.ItemContainer;
import zombie.Lua.LuaManager;
import zombie.network.GameServer;

/** Dedicated/Coop only. Combine a synchronous add and the same output's final
 * inventory-sync replacement. There is no packet queue beyond perform(). */
@Patch(className = "zombie.core.NetTimedAction", methodName = "perform", warmUp = true, strictMatch = true)
public final class PatchHandcraftOutput {
    private static final ThreadLocal<PatchHandcraftOutput> ACTIVE = new ThreadLocal<>();
    private final HandcraftLogic logic;
    private final ItemContainer target;
    private InventoryItem pending;
    private boolean closed;

    private PatchHandcraftOutput(HandcraftLogic logic) {
        this.logic = logic;
        this.target = logic.getPlayer().getInventory();
    }

    @Patch.OnEnter
    public static void enter(@Patch.This NetTimedAction net,
            @Patch.Local("outputScope") PatchHandcraftOutput scope) {
        scope = PatchHandcraftOutput.begin(net);
    }

    @Patch.OnExit(onThrowable = Throwable.class)
    public static void exit(@Patch.Local("outputScope") PatchHandcraftOutput scope) {
        if (scope != null) scope.finish();
    }

    public static PatchHandcraftOutput begin(NetTimedAction net) {
        if (!GameServer.server) return null;
        var outer = ACTIVE.get();
        if (outer != null) { outer.flush(); return null; }
        var a = net.action;
        if (a == null || !"ISHandcraftAction".equals(net.type) || a.rawget("craftBench") != null
                || !(a.rawget("logic") instanceof HandcraftLogic logic)
                || !(a.rawget("character") instanceof IsoPlayer player) || player != logic.getPlayer()
                || !(a.rawget("manualInputs") instanceof KahluaTable inputs)
                || logic.getRecipe() != a.rawget("craftRecipe") || !SeriesLogic.stone(logic.getRecipe())
                || LuaManager.env == null || !(LuaManager.env.rawget("VanillaB42MPInventorySyncFix") instanceof KahluaTable sync)
                || sync.rawget("handcraftPerformRecipeOriginal") == null) return null;
        // The server sees only constructor parameters. Require multiple candidates
        // in the fixed stone slot. Never infer a batch from elapsed time.
        var recipe = logic.getRecipe();
        int slot = recipe.getIndexForIO(recipe.getInputs().get(2));
        if (!(inputs.rawget(slot) instanceof List<?> list) || list.size() < 2
                || !(list.get(0) instanceof InventoryItem rock) || !"Base.Stone2".equals(rock.getFullType())) return null;
        var scope = new PatchHandcraftOutput(logic);
        ACTIVE.set(scope);
        return scope;
    }

    public static boolean defer(ItemContainer inv, InventoryItem item) {
        if (!GameServer.server) return false;
        var scope = ACTIVE.get();
        if (scope == null || scope.closed) return false;
        if (scope.pending != null) { scope.flush(); return false; }
        if (inv == null || inv != scope.target || item == null || inv != item.getContainer()
                || !"Base.StoneBlock".equals(item.getFullType())) return false;
        var outputs = new ArrayList<InventoryItem>();
        scope.logic.getCreatedOutputItems(outputs);
        if (outputs.size() != 1 || outputs.get(0) != item) return false;
        scope.pending = item;
        return true;
    }

    public static boolean combine(ItemContainer inv, InventoryItem before, InventoryItem after) {
        if (!GameServer.server) return false;
        var scope = ACTIVE.get();
        if (scope == null || scope.pending == null) return false;
        boolean same = scope.target == inv && scope.pending == before && before == after
                && inv == before.getContainer() && inv.contains(before);
        scope.flush();
        return same;
    }

    private void flush() {
        var item = pending;
        pending = null;
        closed = true;
        if (item != null) GameServer.sendAddItemToContainer(target, item);
    }

    public void finish() {
        ACTIVE.remove();
        flush();
    }
}
