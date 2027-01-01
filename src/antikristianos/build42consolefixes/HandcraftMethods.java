package antikristianos.build42consolefixes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import zombie.entity.components.resources.ResourceType;
import zombie.inventory.InventoryItem;
import zombie.inventory.ItemContainer;
import zombie.scripting.entity.components.crafting.InputScript;
import se.krka.kahlua.j2se.J2SEPlatform;
import se.krka.kahlua.luaj.compiler.LuaCompiler;
import se.krka.kahlua.vm.*;
import zombie.Lua.LuaManager;
import zombie.scripting.objects.ItemTag;
import zombie.characters.IsoGameCharacter;
import zombie.entity.components.crafting.recipe.HandcraftLogic;
import zombie.iso.IsoObject;
import zombie.scripting.entity.components.crafting.CraftRecipe;

/** Specialize only verified, closed vanilla functions. Do not edit the installed Lua,
 * the global compiler, network constructors, upvalues, or other mods' wrappers. */
final class HandcraftMethods {
    private HandcraftMethods() {}
    static KahluaTable prepare(Path root) {
        var platform = J2SEPlatform.getInstance();
        var tools = platform.newTable();
        var env = LuaManager.env;
        var meta = KahluaUtil.getClassMetatables(platform, env);
        Object parent = meta.rawget(HandcraftLogic.class);
        if (parent != null) meta.rawset(SeriesLogic.class, parent);
        tools.rawset("currentAction", (JavaFunction) (f, n) -> f.push(n == 1 && f.get(0) instanceof HandcraftLogic logic
                ? logic.getCraftActionTable() : null));
        tools.rawset("remember", (JavaFunction) (f, n) -> f.push(n == 1 && parent != null
                && f.get(0) instanceof HandcraftLogic logic ? Order.capture(logic) : null));
        tools.rawset("plan", (JavaFunction) (f, n) -> {
            if (n != 4 || !(f.get(0) instanceof Order order) || !(f.get(1) instanceof ArrayList<?> sources)
                    || (f.get(2) != null && !(f.get(2) instanceof IsoObject))) return 0;
            var containers = new ArrayList<ItemContainer>(sources.size());
            for (var entry : sources) {
                if (!(entry instanceof ItemContainer itemContainer)) return 0;
                containers.add(itemContainer);
            }
            return f.push(order.resolve(containers, (IsoObject) f.get(2), Boolean.TRUE.equals(f.get(3))));
        });
        tools.rawset("stacks", (JavaFunction) (f, n) -> f.push(n == 3 && f.get(0) instanceof KahluaTable pane
                && f.get(1) instanceof zombie.characters.IsoPlayer player && f.get(2) instanceof CraftRecipe recipe
                && SeriesLogic.stone(recipe) && HandcraftStacks.update(pane, player)));
        tools.rawset("avatar", (JavaFunction) (f, n) -> f.push(n == 1 && f.get(0) instanceof LuaClosure fn
                ? avatarTarget(fn) : null));
        tools.rawset("safe", (JavaFunction) (f, n) -> f.push(n == 1 && f.get(0) instanceof KahluaTable action
                && avatarSafe(action)));
        tools.rawset("factory", (JavaFunction) (f, n) -> {
            if (n < 1 || !(f.get(0) instanceof KahluaTable a)
                    || !(a.rawget("character") instanceof IsoGameCharacter player)
                    || !(a.rawget("craftRecipe") instanceof CraftRecipe recipe)
                    || a.rawget("craftBench") != null || parent == null
                    || recipe.hasLuaCall(CraftRecipe.LuaCall.OnTest)) return 0;
            Object target = a.rawget("isoObject");
            if (target != null && !(target instanceof IsoObject)) return 0;
            boolean manual = a.rawget("manualInputs") instanceof KahluaTable;
            if (n > 1 && f.get(1) instanceof SeriesLogic spare && spare.recycle(player, (IsoObject)target, recipe, manual))
                return f.push(spare);
            var logic = new SeriesLogic(player, (IsoObject) target);
            logic.configure(manual);
            return f.push(logic);
        });
        tools.rawset("compact", (JavaFunction) (f, n) -> f.push(n == 1 && f.get(0) instanceof KahluaTable a
                && a.rawget("logic") instanceof SeriesLogic logic && a.rawget("manualInputs") instanceof KahluaTable inputs
                && logic.compact(inputs)));
        tools.rawset("handoff", (JavaFunction) (f, n) -> {
            if (n == 0 || !(f.get(0) instanceof zombie.characters.CharacterTimedActions.LuaTimedActionNew old)
                    || old.getTable().rawget("b42cfPendingPose") != old) return 0;
            old.loopAction = false;
            if (n == 1) return f.push(true);
            if (n == 4 && f.get(1) instanceof KahluaTable action)
                return f.push(PatchHandcraftPose.resume(old, action, f.get(2), f.get(3)));
            PatchHandcraftPose.release(old);
            return 0;
        });
        tools.rawset("resolve", (JavaFunction) (f, n) -> f.push(n == 1 && f.get(0) instanceof KahluaTable a
                && a.rawget("character") instanceof IsoGameCharacter player
                && a.rawget("manualInputs") instanceof KahluaTable inputs
                && SeriesLogic.resolve(player.getInventory(), inputs)));
        try {
            String input = read(root, "client/Entity/ISUI/CraftRecipe/ISWidgetInput.lua");
            String action = read(root, "shared/Entity/TimedActions/ISHandcraftAction.lua");
            String widget = read(root, "client/Entity/ISUI/CraftRecipe/ISWidgetHandCraftControl.lua");
            String list = read(root, "client/ISUI/ISScrollingListBox.lua");
            String panel = read(root, "client/Entity/ISUI/CraftRecipe/ISHandCraftPanel.lua");
            tools.rawset("variant", (JavaFunction) (f, n) -> {
                if (n != 2 || !(f.get(0) instanceof LuaClosure original)
                        || !(f.get(1) instanceof String name)) return 0;
                try {
                    var fn = variant(original, name.equals("addItem") ? list :
                            name.equals("refreshRecipeList") ? panel :
                            name.equals("prerender") ? widget : name.equals("updateValues") ? input : action, name);
                    if (fn != null) return f.push(fn);
                } catch (IOException | RuntimeException e) {
                    System.out.println("[B42CF Handcraft] stock " + name + " " + e);
                }
                return 0;
            });
        } catch (IOException e) {
            System.out.println("[B42CF Handcraft] vanilla methods unavailable " + e);
        }
        tools.rawset("newDrag", (JavaFunction) (f, n) -> f.push(new HandcraftDrag()));
        try {
            String scroll = read(root, "client/ISUI/ISScrollingListBox.lua");
            tools.rawset("viewport", (JavaFunction) (f, n) -> {
                if (n != 1 || !(f.get(0) instanceof LuaClosure original)) return 0;
                try {
                    var fn = viewport(original, scroll);
                    if (fn != null) return f.push(fn);
                } catch (IOException | RuntimeException e) {
                    System.out.println("[B42CF Rows] viewport unavailable " + e);
                }
                return 0;
            });
            // Compare closures without executing the installed file. doDrawNode captures
            // font metrics, so compiling the method in isolation would change its upvalues.
            String rows = read(root, "client/Entity/ISUI/CraftRecipe/ISRecipeScrollingListBox.lua");
            var functions = LuaCompiler.loadstring(rows, "B42CF-rows", env).prototype.prototypes;
            tools.rawset("ownAdd", (JavaFunction) (f, n) -> f.push(n == 1
                    && f.get(0) instanceof se.krka.kahlua.j2se.KahluaTableImpl table
                    && table.delegate.containsKey("addItem")));
            tools.rawset("stockRow", (JavaFunction) (f, n) -> {
                if (n != 1 || !(f.get(0) instanceof LuaClosure row) || row.env != env) return 0;
                var live = row.prototype;
                var keys = Arrays.asList(live.constants);
                if (!(keys.contains("getFavouriteModDataString") && keys.contains("cachedHeight"))
                        && !(keys.contains("doDrawGroup") && keys.contains("doDrawNode"))
                        && !(keys.contains("getOnAddToMenu") && keys.contains("addItem"))) return 0;
                for (var stock : functions) {
                    if (stock.numParams == live.numParams
                            && stock.numUpvalues == live.numUpvalues && stock.isVararg == live.isVararg
                            && Arrays.equals(stock.code, live.code) && Arrays.equals(stock.constants, live.constants))
                        return f.push(true);
                }
                return 0;
            });
        } catch (IOException | RuntimeException e) {
            System.out.println("[B42CF Handcraft] stock row fallback " + e);
        }
        return tools;
    }

    // A queued request owns the choices made at click time, never a container or a live widget selection.
    record Choice(int id, String type) {}
    record Slot(InputScript input, List<Choice> choices) {}
    record Order(IsoGameCharacter player, CraftRecipe recipe, float ratio, boolean manual, List<Slot> slots) {
        static Order capture(HandcraftLogic source) {
            var recipe = source.getRecipe();
            if (recipe == null || source.getCraftBench() != null || source.isCraftActionInProgress()) return null;
            var slots = new ArrayList<Slot>();
            boolean manual = source.isManualSelectInputs();
            if (manual) {
                for (var input : recipe.getInputs()) {
                    if (input.getResourceType() != ResourceType.Item) continue;
                    var choices = new ArrayList<Choice>();
                    for (var item : source.getManualInputsFor(input, new ArrayList<>()))
                        choices.add(new Choice(item.getID(), item.getFullType()));
                    slots.add(new Slot(input, choices));
                }
            }
            return new Order(source.getPlayer(), recipe, source.getRecipeData().getVariableInputRatio(), manual, slots);
        }

        HandcraftLogic resolve(ArrayList<ItemContainer> containers, IsoObject surface, boolean force) {
            // Isolate this recipe from later changes to the open window. No setRecipes or UI listeners.
            var logic = new SeriesLogic(player, surface);
            logic.configure(manual);
            logic.setContainers(containers);
            logic.setRecipe(recipe);
            logic.setTargetVariableInputRatio(ratio);
            if (manual) {
                var byId = new HashMap<Integer, InventoryItem>();
                for (var item : logic.getAllItems()) {
                    int id = item.getID();
                    if (byId.containsKey(id) && byId.get(id) != item) byId.put(id, null);
                    else byId.put(id, item);
                }
                logic.setManualSelectInputs(true);
                logic.clearManualInputs();
                for (var slot : slots) {
                    var items = new ArrayList<InventoryItem>();
                    for (var choice : slot.choices) {
                        var item = byId.get(choice.id);
                        if (item == null || !choice.type.equals(item.getFullType())) return null;
                        items.add(item);
                    }
                    if (!items.isEmpty() && (!logic.setManualInputsFor(slot.input, items)
                            || !logic.getManualInputsFor(slot.input, new ArrayList<>()).equals(items))) return null;
                }
            }
            if (!logic.canPerformCurrentRecipe() && !force) return null;
            return logic;
        }
    }

    // Recognize only the installed wrapper's three upvalues, constants, code and origin.
    // The middle upvalue is the previous handler, including all earlier mods.
    static Object avatarTarget(LuaClosure handler) {
        var p = handler.prototype;
        if (p.origin == null || p.numUpvalues != 3 || p.numParams != 1 || p.prototypes.length != 0
                || !Arrays.equals(p.constants, new Object[]{"character", 8d})
                || Arrays.hashCode(p.code) != 2024213626
                || !(String.valueOf(p.origin.filename()).endsWith("TTF_BCI_AvatarOptionsUI.lua")
                    || String.valueOf(p.origin.file()).endsWith("TTF_BCI_AvatarOptionsUI.lua"))) return null;
        var target = handler.upvalues[1].getValue();
        return target instanceof LuaClosure || target instanceof JavaFunction ? target : null;
    }

    static boolean avatarSafe(KahluaTable action) {
        if (!(action.rawget("logic") instanceof SeriesLogic logic) || !SeriesLogic.stone(logic.getRecipe())
                || action.rawget("character") != logic.getPlayer() || action.rawget("recipeItem") != null
                || !(action.rawget("items") instanceof java.util.List<?> items) || items.isEmpty()) return false;
        var data = logic.getRecipeData();
        return safe(items) && safe(data.getAllInputItems()) && safe(data.getAllKeepInputItems());
    }

    private static boolean safe(java.util.List<?> items) {
        for (var entry : items) {
            if (!(entry instanceof zombie.inventory.InventoryItem item)) return false;
            if (item.hasTag(ItemTag.GAS_MASK) || item.hasTag(ItemTag.RESPIRATOR)
                    || item.hasTag(ItemTag.IMPROVISED_GAS_MASK) || item.hasTag(ItemTag.SCBA)) return false;
        }
        return true;
    }

    private static String read(Path root, String file) throws IOException {
        return Files.readString(root.resolve(file)).replace("\r", "");
    }

    private static String once(String src, String from, String to) {
        if (src.indexOf(from) < 0 || src.indexOf(from) != src.lastIndexOf(from))
            throw new IllegalStateException("unknown method body");
        return src.replace(from, to);
    }

    // Retain the game's exact stencil, scrolling, tooltip and header paths. Only the
    // item loop is replaced. Both the installed file and the live closure must match.
    private static LuaClosure viewport(LuaClosure original, String src) throws IOException {
        var live = original.prototype;
        if (original.env != LuaManager.env || live.prototypes.length != 0 || live.numUpvalues > 1) return null;
        int start = src.indexOf("function ISScrollingListBox:prerender()");
        if (start < 0) return null;
        int end = src.indexOf("\nend", start);
        if (end < 0) return null;
        String body = src.substring(start, end + 4);
        String prefix = live.numUpvalues == 0 ? "" : "local FONT_HGT_SMALL\n";
        String fn = prefix + once(body, "function ISScrollingListBox:prerender()", "return function(self)");
        var expected = LuaCompiler.loadstring(fn, "B42CF-scroll-check", original.env).prototype.prototypes[0];
        if (live.numParams != expected.numParams || live.isVararg != expected.isVararg
                || live.numUpvalues != expected.numUpvalues || !Arrays.equals(live.code, expected.code)
                || !Arrays.equals(live.constants, expected.constants)) return null;
        int loop = fn.indexOf("local i = 1;");
        int after = fn.indexOf("self:setScrollHeight((y))", loop);
        if (loop < 0 || after < 0 || !fn.substring(loop, after).contains("self:doDrawItem(y, v, alt)")) return null;
        String patched = fn.substring(0, loop) + "y = self:b42cfDrawViewport(altBg)\n" + fn.substring(after);
        var code = LuaCompiler.loadstring(patched, "B42CF-viewport", original.env).prototype.prototypes[0];
        if (code.numUpvalues != live.numUpvalues) return null;
        var compiled = new LuaClosure(code, original.env);
        for (int i = 0; i < code.numUpvalues; ++i) compiled.upvalues[i] = original.upvalues[i];
        return compiled;
    }


    private static LuaClosure variant(LuaClosure original, String src, String name) throws IOException {
        var live = original.prototype;
        if (live.numUpvalues != 0 || live.prototypes.length != 0 || original.env != LuaManager.env) return null;
        boolean poseOnly = name.equals("poseStart");
        if (poseOnly) name = "start";
        String header = "function " + (name.equals("addItem") ? "ISScrollingListBox" :
                name.equals("refreshRecipeList") ? "ISHandCraftPanel" :
                name.equals("prerender") ? "ISWidgetHandCraftControl" : name.equals("updateValues") ? "ISWidgetInput" : "ISHandcraftAction")
                + ":" + name + "(";
        int begin = src.indexOf(header);
        if (begin < 0 || begin != src.lastIndexOf(header)) return null;
        int end = src.indexOf("\nend", begin);
        if (end < 0) return null;
        String body = src.substring(begin + header.length(), end + 4);
        String fn = "return function(self" + (body.startsWith(")") ? "" : ",") + body;
        var expected = LuaCompiler.loadstring(fn, "B42CF-check", original.env).prototype.prototypes[0];
        if (live.numParams != expected.numParams || live.isVararg != expected.isVararg
                || !Arrays.equals(live.code, expected.code) || !Arrays.equals(live.constants, expected.constants))
            return null;
        switch (name) {
            case "addItem" -> {
                fn = once(fn, "self:setScrollHeight(self:getScrollHeight()+i.height);", "");
                fn = once(fn, "table.insert(self.items, i);", "self.items[i.itemindex] = i");
            }
            case "refreshRecipeList" -> {
                int normal = fn.indexOf("if self.recipeQuery then");
                int all = fn.indexOf("if self.seeAllRecipe then", normal);
                if (normal < 0 || all < 0 || !fn.substring(normal, all).contains("CraftRecipeManager.queryRecipes")
                        || !fn.substring(all).contains("self.logic:setRecipes(ScriptManager.instance:getAllCraftRecipes())"))
                    return null;
                fn = fn.substring(0, normal) + fn.substring(all);
            }
            case "start" -> {
                fn = once(fn, "function(self)", "function(self, prepared, resolve, tools, batch)");
                fn = once(fn, "self:setOverrideHandModels(self.logic:getModelHandOne(), self.logic:getModelHandTwo());", """
                        local one, two = self.logic:getModelHandOne(), self.logic:getModelHandTwo()
                        local carry = batch and batch.handoff and tools.handoff(batch.handoff,self,one,two)
                        if carry then batch.poses=batch.poses+1 else self:setOverrideHandModels(one,two) end
                        """);
                fn = once(fn, "self:setActionAnim(self.actionScript:getActionAnim());",
                        "if not carry then self:setActionAnim(self.actionScript:getActionAnim()) end");
                fn = once(fn, "if self.actionScript:getAnimVarKey() then",
                        "if not carry and self.actionScript:getAnimVarKey() then");
                // Keep the entire Vanilla validation path for recipes with OnTest.
                if (poseOnly) break;
                fn = once(fn, "self.craftStarted = true", """
                        if batch and possible and tools.compact(self) then batch.short=batch.short+1 end
                        self.craftStarted = true""");
                fn = once(fn, "self:fixManualInputs()", "if not resolve(self) then self:fixManualInputs() end");
                fn = once(fn, "HandcraftLogic.new(self.character, self.craftBench, self.isoObject)", "prepared");
                fn = once(fn, "self.logic:canPerformCurrentRecipe()\n",
                        "local possible = self.logic:canPerformCurrentRecipe()\n");
                fn = once(fn, "not self.logic:canPerformCurrentRecipe() then", "not possible then");
                fn = once(fn, "if self.logic:getRecipeData() then",
                        "local data = self.logic:getRecipeData()\n if data then");
                fn = once(fn, "self.logic:getRecipeData():getAllInputItems()", "data:getAllInputItems()");
            }
            case "clearItemsProgressBar" -> {
                fn = once(fn, "if self.items then", "local job\n if self.items then");
                fn = once(fn, "item:setJobType(self.craftRecipe:getTranslationName())",
                        "job = job or self.craftRecipe:getTranslationName()\n item:setJobType(job)");
                fn = once(fn, "self.recipeItem:setJobType(self.craftRecipe:getTranslationName())",
                        "self.recipeItem:setJobType(job or self.craftRecipe:getTranslationName())");
            }
            case "fixMovedItems" -> fn = once(fn, "if item2 ~= nil then", "if item2 ~= nil and item2 ~= item then");
            case "updateValues" -> fn = once(fn, "self:calculateLayout(self.width,self.height);", """
                    local p=self.primary
                    if self.secondary or not p or not p.label or self.b42cfIcon~=p.iconText
                        or self.b42cfLabel~=p.label.name or self.b42cfW~=self.width or self.b42cfH~=self.height
                        or self.b42cfSlot~=self.inputScript or self.b42cfPrimary~=p then
                        self:calculateLayout(self.width,self.height)
                        if p and p.label then
                            self.b42cfIcon,self.b42cfLabel=p.iconText,p.label.name
                            self.b42cfW,self.b42cfH=self.width,self.height
                            self.b42cfSlot,self.b42cfPrimary=self.inputScript,p
                        end
                    end""");
            case "prerender" -> {
                fn = once(fn, "function(self)", "function(self, currentAction)");
                fn = once(fn, "if self.logic and self.logic:isCraftActionInProgress() and self.logic:getCraftActionTable() then",
                        "local action = self.logic and self.logic:isCraftActionInProgress() and currentAction(self.logic)\n if action then");
                fn = once(fn, "local action = self.logic:getCraftActionTable();", "");
                fn = once(fn, "local mm", """
                        local format = getText("IGUI_CraftingWindow_TimeRequired")
                        if self.b42cfSeconds ~= seconds or self.b42cfFormat ~= format
                            or self.durationLabel.name ~= self.b42cfDuration then
                        self.b42cfSeconds, self.b42cfFormat = seconds, format
                        local mm""");
                fn = once(fn, "string.format(getText(\"IGUI_CraftingWindow_TimeRequired\")", "string.format(format");
                fn = once(fn, "self.durationLabel:setName(text)",
                        "self.durationLabel:setName(text)\n self.b42cfDuration=text end");
                fn = once(fn, "self.progressBar:setProgress(action:getJobDelta());",
                        "local delta=action:getJobDelta()\n self.progressBar:setProgress(delta)");
                fn = once(fn, "local title = tostring(round(action:getJobDelta()*100, 0))..\"%\"", """
                        local pct = round(delta*100, 0)
                        if pct ~= self.b42cfPercent or self.progressBar.text ~= self.b42cfTitle then
                        local title=tostring(pct).."%"
                        self.b42cfPercent, self.b42cfTitle = pct, title""");
                fn = once(fn, "self.progressBar:setText(title);", "self.progressBar:setText(title) end");
            }
            default -> { return null; }
        }
        var result = LuaCompiler.loadstring(fn, "B42CF-" + name, original.env).prototype.prototypes[0];
        return new LuaClosure(result, original.env);
    }
}
