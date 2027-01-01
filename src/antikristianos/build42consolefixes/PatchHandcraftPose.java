package antikristianos.build42consolefixes;

import java.util.Objects;
import me.zed_0xff.zombie_buddy.Patch;
import se.krka.kahlua.vm.KahluaTable;
import se.krka.kahlua.vm.LuaClosure;
import zombie.characters.CharacterTimedActions.LuaTimedActionNew;
import zombie.network.GameServer;
import zombie.scripting.objects.TimedActionScript;

/** A single synchronous perform -> begin -> start. Never hold a pose over a tick. */
@Patch(className = "zombie.characters.CharacterTimedActions.LuaTimedActionNew", methodName = "perform",
        warmUp = true, strictMatch = true)
public final class PatchHandcraftPose {
    private PatchHandcraftPose() {}

    @Patch.OnEnter
    public static void enter(@Patch.This LuaTimedActionNew action, @Patch.Local("pose") SeriesLogic logic) {
        logic = PatchHandcraftPose.hold(action);
    }

    @Patch.OnExit(onThrowable = Throwable.class)
    public static void exit(@Patch.This LuaTimedActionNew action, @Patch.Local("pose") SeriesLogic logic) {
        if (logic != null) PatchHandcraftPose.release(logic);
    }

    public static SeriesLogic hold(LuaTimedActionNew old) {
        if (GameServer.server || old.forceStop || old.loopAction || !old.overrideHandModels
                || old.animVariables.size() != 1 || !"PerformingAction".equals(old.animVariables.get(0))) return null;
        KahluaTable table = old.getTable();
        if (!(table.rawget("logic") instanceof SeriesLogic logic) || logic.held != null
                || !(table.rawget("b42cfFollowing") instanceof LuaClosure)
                || table.rawget("b42cfSeries") != table.rawget("b42cfFollowing")
                || table.rawget("action") != old || table.rawget("craftRecipe") != logic.getRecipe()
                || old.chr != logic.getPlayer() || !SeriesLogic.stone(logic.getRecipe())
                || !(table.rawget("actionScript") instanceof TimedActionScript script)
                || script.getAnimVarKey() != null || !"HammerSmashSurface".equals(script.getActionAnim())
                || !old.chr.getVariableBoolean("IsPerformingAnAction")
                || !script.getActionAnim().equals(old.chr.getVariableString("PerformingAction"))) return null;
        logic.held = old;
        // Only the base perform call sees this flag. Progress and all callbacks still run.
        old.loopAction = true;
        return logic;
    }

    public static void release(SeriesLogic logic) {
        var old = logic.held;
        if (old == null) return;
        logic.held = null;
        old.loopAction = false;
        old.stopTimedActionAnim();
    }

    static boolean resume(SeriesLogic logic, KahluaTable action, Object primary, Object secondary) {
        var old = logic.held;
        if (old == null) return false;
        var previous = old.getTable();
        if (!(action.rawget("action") instanceof LuaTimedActionNew next) || next == old
                || next.chr != old.chr || next.forceStop || next.loopAction || next.overrideHandModels
                || !next.animVariables.isEmpty() || old.getPrimaryHandItem() != null || old.getSecondaryHandItem() != null
                || previous.rawget("b42cfSeries") != action.rawget("b42cfSeries")
                || previous.rawget("actionScript") != action.rawget("actionScript")
                || previous.rawget("isoObject") != action.rawget("isoObject")
                || previous.rawget("craftRecipe") != action.rawget("craftRecipe")
                || !Objects.equals(primary, old.getPrimaryHandMdl()) || !Objects.equals(secondary, old.getSecondaryHandMdl())
                || !"HammerSmashSurface".equals(old.chr.getVariableString("PerformingAction"))
                || !old.chr.getVariableBoolean("IsPerformingAnAction")) {
            release(logic);
            return false;
        }
        next.setOverrideHandModelsObject(primary, secondary, false);
        next.animVariables.add("PerformingAction");
        old.loopAction = old.overrideHandModels = false;
        logic.held = null;
        return true;
    }
}
