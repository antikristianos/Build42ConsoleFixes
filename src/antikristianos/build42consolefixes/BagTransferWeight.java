package antikristianos.build42consolefixes;

import se.krka.kahlua.vm.JavaFunction;
import se.krka.kahlua.vm.KahluaThread;
import se.krka.kahlua.vm.LuaCallFrame;
import se.krka.kahlua.vm.LuaClosure;
import zombie.Lua.LuaManager;
import zombie.characters.IsoPlayer;
import zombie.inventory.ItemContainer;
import zombie.inventory.types.InventoryContainer;
import zombie.network.GameClient;
import zombie.network.GameServer;

/** One synchronous UI pass. No stored bag references or capacity decisions between passes. */
public final class BagTransferWeight {
    private static final ThreadLocal<BagTransferWeight> ACTIVE = new ThreadLocal<>();
    private final KahluaThread thread;
    private final ItemContainer bag;
    private final Object preview, page, drag, hasRoomFor, constructor;
    private final Object tooltip, weightGetter;
    private int count = -1;
    private float weight;

    private BagTransferWeight(LuaCallFrame frame, ItemContainer bag) {
        this.thread = frame.getThread();
        this.bag = bag;
        this.preview = frame.get(4);
        this.page = frame.get(3);
        this.drag = frame.get(5);
        this.hasRoomFor = frame.get(8);
        this.constructor = GameClient.client ? frame.get(6) : null;
        this.tooltip = this.weightGetter = null;
    }

    private BagTransferWeight(LuaCallFrame frame, ItemContainer bag, Object tooltip) {
        this.thread = frame.getThread();
        this.bag = bag;
        this.page = frame.get(2);
        this.tooltip = tooltip;
        this.weightGetter = frame.get(1);
        this.preview = this.drag = this.hasRoomFor = this.constructor = null;
    }

    public static void install() {
        if (LuaManager.env != null && !GameServer.server) {
            LuaManager.env.rawset("ConsoleFixesBagPass", (JavaFunction) BagTransferWeight::run);
            LuaManager.env.rawset("ConsoleFixesCapacityTooltip", (JavaFunction) BagTransferWeight::tooltip);
        }
    }

    // CleanUI builds its tooltip from a direct getter, bypassing ISInventoryPage.loadWeight.
    // Reuse that one measurement, including through Proximity's outer button wrapper.
    private static int tooltip(LuaCallFrame frame, int arguments) {
        if (arguments < 7 || !(frame.get(0) instanceof LuaClosure original)
                || !(frame.get(1) instanceof JavaFunction) || !(frame.get(3) instanceof ItemContainer target)
                || !(frame.get(6) instanceof String label)) return 0;
        var outer = ACTIVE.get();
        var scope = new BagTransferWeight(frame, target, label);
        var args = new Object[arguments - 2];
        for (int i = 0; i < args.length; i++) args[i] = frame.get(i + 2);
        ACTIVE.set(scope);
        try {
            return frame.push(Boolean.TRUE, scope.thread.call(original, args));
        } finally {
            if (outer == null) ACTIVE.remove();
            else ACTIVE.set(outer);
        }
    }

    private static int run(LuaCallFrame frame, int arguments) {
        // Decline unsupported calls. The Lua wrapper then delegates directly to the original.
        if (arguments < 9 || !(frame.get(0) instanceof ItemContainer target)
                || !(frame.get(1) instanceof IsoPlayer player)
                || !(frame.get(2) instanceof LuaClosure original)
                || !(target.getContainingItem() instanceof InventoryContainer pack)
                || pack.getInventory() != target || pack.getContainer() != player.getInventory()
                || player.getWornItems() == null || !player.getWornItems().contains(pack)
                || target.getAcceptItemFunction() != null
                || target.getVehiclePart() != null || target.hasWorldItem()) return 0;

        BagTransferWeight outer = ACTIVE.get();
        boolean preview = original == frame.get(4);
        // A drop calls update again after reset. Share only this nested preview with its drop.
        if (preview && outer != null && outer.bag == target && outer.preview == original) return 0;
        var scope = new BagTransferWeight(frame, target);
        ACTIVE.set(scope);
        try {
            Object[] args = preview ? new Object[]{frame.get(3)} : new Object[]{frame.get(3), frame.get(7)};
            Object result = scope.thread.call(original, args);
            return frame.push(Boolean.TRUE, result);
        } finally {
            if (outer == null) ACTIVE.remove();
            else ACTIVE.set(outer);
        }
    }

    public static BagTransferWeight current(ItemContainer target) {
        var scope = ACTIVE.get();
        if (scope == null || scope.bag != target) return null;
        // A mod can wrap both UI methods. Match the actual hasRoomFor invoker and UI
        // receiver, so a queued action or a later refresh still reads live weight.
        var coroutine = scope.thread.currentCoroutine;
        var caller = coroutine.getParentNoAssert(1);
        if (caller == null || caller.closure == null) return null;
        var current = coroutine.currentCallFrame();
        if (current == null || current.javaFunction == null || current.getTop() == 0
                || current.get(0) != target) return null;
        if (scope.tooltip != null) {
            return current.javaFunction == scope.weightGetter && current.getTop() == 1
                    && caller.getTop() >= 5 && caller.get(0) == scope.page
                    && caller.get(1) == target && caller.get(4) == scope.tooltip ? scope : null;
        }
        if (caller.closure == scope.constructor && current.getTop() == 1) return scope;
        if (current.javaFunction != scope.hasRoomFor || caller.getTop() == 0) return null;
        Object receiver = caller.get(0);
        return receiver == scope.page || receiver == scope.drag ? scope : null;
    }

    public boolean ready() { return count == bag.getItems().size(); }

    public float readOrRemember(float measured) {
        if (tooltip != null) return ItemContainer.floatingPointCorrection(measured);
        if (!ready()) {
            weight = measured;
            count = bag.getItems().size();
        }
        return weight;
    }
}
