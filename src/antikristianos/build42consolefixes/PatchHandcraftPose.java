package antikristianos.build42consolefixes;

import java.util.Objects;
import me.zed_0xff.zombie_buddy.Patch;
import se.krka.kahlua.vm.KahluaTable;
import se.krka.kahlua.vm.LuaClosure;
import zombie.characters.CharacterTimedActions.LuaTimedActionNew;
import zombie.network.GameServer;
import zombie.entity.components.crafting.recipe.HandcraftLogic;
import zombie.scripting.objects.ActionSoundTime;
import zombie.scripting.objects.TimedActionScript;

/** A single synchronous perform -> begin -> start. Never hold a pose over a tick. */
@Patch(className = "zombie.characters.CharacterTimedActions.LuaTimedActionNew", methodName = "perform",
        warmUp = true, strictMatch = true)
public final class PatchHandcraftPose {
    private PatchHandcraftPose() {}

    @Patch.OnEnter
    public static void enter(@Patch.This LuaTimedActionNew action, @Patch.Local("pose") LuaTimedActionNew pose) {
        pose = PatchHandcraftPose.hold(action);
    }

    @Patch.OnExit(onThrowable = Throwable.class)
    public static void exit(@Patch.Local("pose") LuaTimedActionNew pose) {
        if (pose != null) PatchHandcraftPose.release(pose);
    }

    private static boolean matches(LuaTimedActionNew action, TimedActionScript script) {
        var anim = script.getActionAnim();
        var key = script.getAnimVarKey();
        var vars = action.animVariables;
        // A sound triggered specifically by StartActionAnim needs a new animation start.
        if (anim == null || anim.isBlank() || (script.getSound() != null
                && script.getSoundTime() == ActionSoundTime.ANIMATION_START)
                || vars.size() != (key == null ? 1 : 2) || !"PerformingAction".equals(vars.get(0))
                || !action.chr.getVariableBoolean("IsPerformingAnAction")
                || !anim.equals(action.chr.getVariableString("PerformingAction"))) return false;
        return key == null || (!key.isBlank() && key.equals(vars.get(1)) && script.getAnimVarVal() != null
                && script.getAnimVarVal().equals(action.chr.getVariableString(key)));
    }

    public static LuaTimedActionNew hold(LuaTimedActionNew old) {
        if (GameServer.server || old.forceStop || old.loopAction || !old.overrideHandModels) return null;
        KahluaTable table = old.getTable();
        if (table == null || !(table.rawget("b42cfFollowing") instanceof LuaClosure)
                || table.rawget("b42cfSeries") != table.rawget("b42cfFollowing")
                || table.rawget("b42cfPendingPose") != null || table.rawget("craftBench") != null
                || !(table.rawget("logic") instanceof HandcraftLogic logic) || logic.getRecipe() == null
                || table.rawget("action") != old || table.rawget("craftRecipe") != logic.getRecipe()
                || old.chr != logic.getPlayer() || table.rawget("isoObject") != logic.getIsoObject()
                || !(table.rawget("actionScript") instanceof TimedActionScript script)
                || !matches(old, script)) return null;
        // Scope the handoff to this perform call, independently of recipe data reuse.
        table.rawset("b42cfPendingPose", old);
        old.loopAction = true;
        return old;
    }

    public static void release(LuaTimedActionNew old) {
        if (old.getTable().rawget("b42cfPendingPose") != old) return;
        old.getTable().rawset("b42cfPendingPose", null);
        old.loopAction = false;
        old.stopTimedActionAnim();
    }

    static boolean resume(LuaTimedActionNew old, KahluaTable action, Object primary, Object secondary) {
        var previous = old.getTable();
        if (previous.rawget("b42cfPendingPose") != old) return false;
        if (!(action.rawget("action") instanceof LuaTimedActionNew next) || next == old
                || next.getTable() != action || next.chr != old.chr || old.forceStop || next.forceStop
                || next.loopAction || next.overrideHandModels || action.rawget("craftBench") != null
                || !next.animVariables.isEmpty() || old.getPrimaryHandItem() != null || old.getSecondaryHandItem() != null
                || previous.rawget("b42cfSeries") != action.rawget("b42cfSeries")
                || !(previous.rawget("actionScript") instanceof TimedActionScript script)
                || script != action.rawget("actionScript")
                || previous.rawget("isoObject") != action.rawget("isoObject")
                || previous.rawget("craftRecipe") != action.rawget("craftRecipe")
                || !Objects.equals(primary, old.getPrimaryHandMdl()) || !Objects.equals(secondary, old.getSecondaryHandMdl())
                || !matches(old, script)) {
            release(old);
            return false;
        }
        next.setOverrideHandModelsObject(primary, secondary, false);
        for (String variable : old.animVariables) next.animVariables.add(variable);
        old.loopAction = old.overrideHandModels = false;
        previous.rawset("b42cfPendingPose", null);
        return true;
    }
}
