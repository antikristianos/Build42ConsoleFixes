package antikristianos.build42consolefixes;

import me.zed_0xff.zombie_buddy.Patch;
import se.krka.kahlua.luaj.compiler.LuaCompiler;
import zombie.Lua.LuaManager;
import zombie.network.GameServer;

/** Bind once per client Lua environment, after mod scripts and before the handcraft window opens. */
@Patch(className = "zombie.gameStates.GameLoadingState", methodName = "exit", warmUp = true, strictMatch = true)
public final class PatchHandcraftBatch {
    private PatchHandcraftBatch() { }

    @Patch.OnExit
    public static void exit() { PatchHandcraftBatch.install(); }

    public static void install() {
        if (GameServer.server) return;
        if (LuaManager.env == null || LuaManager.thread == null) {
            System.out.println("[B42CF Handcraft] inactive: missing Lua environment");
            return;
        }
        try {
            var tools = HandcraftMethods.prepare(zombie.ZomboidFileSystem.instance.base.canonicalFile.toPath().resolve("media/lua"));
            var chunk = LuaCompiler.loadstring(HOOKS, "Build42ConsoleFixes/HandcraftBatch", LuaManager.env);
            Object[] result = LuaManager.thread.pcall(chunk, new Object[]{tools});
            if (result.length < 2 || !Boolean.TRUE.equals(result[0]) || !Boolean.TRUE.equals(result[1])) {
                System.out.println("[B42CF Handcraft] inactive: " + java.util.Arrays.toString(result));
            } else if (result.length > 2 && "installed".equals(result[2])) {
                System.out.println("[B42CF Handcraft] active via GameLoadingState.exit");
            }
        } catch (Exception e) {
            System.out.println("[B42CF Handcraft] inactive: " + e);
        }
    }

    // The listener must be a Lua closure. Keep the bindings in the signed client patch.
    private static final String HOOKS = """
        local tools = ...
        local window, panel, widget = ISHandcraftWindow, ISHandCraftPanel, ISWidgetHandCraftControl
        if not window or not panel or not widget or not ISTimedActionQueue or not ISPanel then
            return "missing handcraft UI"
        end
        if panel.b42cfBatchInstalled then return true end
        local create, stop, update = window.createChildren, panel.onStopCraft, panel.update
        local complete, refresh = widget.onHandcraftActionComplete, panel.refreshRecipeList
        if not create or not stop or not update or not complete or not refresh then return "missing methods" end

        -- Keep UI references inside a closure. The networking layer traverses nested Lua tables.
        local function series(action)
            local fetch = action.b42cfSeries
            if fetch then return fetch() end
        end
        -- A warmed-up Lua invoker can return nil even while Java owns an active action.
        local function currentAction(logic)
            if type(logic) == "table" then return logic:getCraftActionTable() end
            return tools.currentAction(logic)
        end
        local actions = ISHandcraftAction
        local function specialize(owner, field, method)
            local old = owner and owner[field]
            if not old or not tools.variant then return false end
            local variant = tools.variant(old, method)
            if not variant then return false end
            local poseStart = method == "start" and tools.variant(old, "poseStart")
            owner[field] = function(self, ...)
                local batch = self.b42cfBatch or series(self)
                if method == "updateValues" and self.logic and self.logic.getCraftActionTable then
                    local current = currentAction(self.logic)
                    if current and current.Type == "ISHandcraftAction" then batch = series(current) end
                end
                if batch then
                    if method == "prerender" then return variant(self, currentAction) end
                    if method ~= "start" then return variant(self, ...) end
                    local prepared = tools.factory(self,batch.spare)
                    if prepared then
                        batch.starts = batch.starts + 1
                        if batch.spare==prepared then batch.reused=batch.reused+1 end
                        batch.spare=nil
                        return variant(self, prepared, tools.resolve,tools,batch)
                    end
                    if batch.handoff then
                        if poseStart and not self.craftBench then
                            return poseStart(self, nil, nil, tools, batch)
                        end
                        tools.handoff(batch.handoff,false)
                    end
                end
                return old(self, ...)
            end
            return true
        end
        -- Project Cook keeps the original slot, and remains the outermost hook.
        local ready = specialize(actions, "start", "start")
            or specialize(PJCK_FrozenCooking, "_originalHandcraftStart", "start")
        specialize(actions, "clearItemsProgressBar", "clearItemsProgressBar")
        specialize(actions, "fixMovedItems", "fixMovedItems")
        specialize(widget, "prerender", "prerender")
        specialize(ISWidgetInput, "updateValues", "updateValues")

        local page = ISInventoryPage
        local finishing, counting, handing
        local function avatar(fn)
            if not __TTF_BCI_HandcraftAvatarRefreshPatchInstalled or not fn then return fn end
            local prior=tools.avatar(fn)
            if not prior then return fn end
            return function(self,...)
                local b=series(self)
                if b and tools.safe(self) then
                    b.avatars=b.avatars+1
                    return prior(self,...)
                end
                return fn(self,...)
            end
        end
        if actions and actions.complete then
            local done=avatar(actions.complete)
            actions.complete=function(self,...)
                local b=series(self)
                local result=done(self,...)
                if b and not b.closed and not isClient() then b.spare=self.logic end
                return result
            end
        end
        if ISBaseTimedAction and ISBaseTimedAction.begin then
            local begin=ISBaseTimedAction.begin
            ISBaseTimedAction.begin=function(self,...)
                if handing and (self.Type~="ISHandcraftAction" or series(self)~=handing
                    or self.craftRecipe~=handing.recipe or not ready) then
                    tools.handoff(handing.handoff,false)
                end
                return begin(self,...)
            end
        end
        if actions and actions.perform and page and page.dirtyUI then
            local perform, dirty, count = avatar(actions.perform), page.dirtyUI, page.updateItemCount
            actions.perform = function(self, ...)
                local batch = series(self)
                if not batch then return perform(self, ...) end
                local previous, prior = finishing, handing
                if self.b42cfPendingPose and tools.handoff(self.b42cfPendingPose) then
                    batch.handoff=self.b42cfPendingPose
                    handing=batch
                end
                finishing = batch
                local ok, result = pcall(perform, self, ...)
                finishing, handing = previous, prior
                batch.handoff=nil
                if ok and not batch.closed and isClient() then batch.spare=self.logic end
                if not ok then error(result) end
                return result
            end
            page.dirtyUI = function(...)
                local batch = finishing
                if not batch then return dirty(...) end
                finishing = nil
                local previous = counting
                counting = batch
                -- A pending CleanUI page rebuild is satisfied by this synchronous rebuild.
                -- Clear before entry so a new notification from any listener survives.
                local pending = page.cleanUISyncContainerRailToPane and page.renderDirty
                if pending then page.renderDirty = false end
                local ok, result = pcall(dirty, ...)
                if not ok and pending then page.renderDirty = true end
                if pending then batch.merged = batch.merged + 1 end
                counting = previous
                if not ok then error(result) end
                return result
            end
            if count and page.cleanUISyncContainerRailToPane then
                local backpacks = page.refreshBackpacks
                -- Only the character rail can be reused. World containers always go through
                -- reachability, Safehouse checks, discovery and the virtual inventory hooks.
                if backpacks and triggerEvent and getSpecificPlayer and ItemTag and ItemType then
                    local function rail(self, batch)
                        local player = batch.view.player
                        local pane = self.inventoryPane
                        if not self.onCharacter or self.player ~= player:getPlayerNum()
                            or player ~= getSpecificPlayer(self.player) or not pane or not self.backpacks
                            or self.forceSelectedContainer or player:getJoypadBind() ~= -1
                            or self.mouseOverColoredContainer or ISMouseDrag and ISMouseDrag.dragging
                            or self.inventory ~= pane.inventory or not self.backpacks[1]
                            or self.backpacks[1].inventory ~= player:getInventory() then return nil end
                        local inv = player:getInventory()
                        local stamp = {self.width,self.height,self.buttonSize,inv:getMaxWeight(),self.inventory}
                        local items, n = inv:getItems(), 1
                        for i=0, items:size()-1 do
                            local item=items:get(i)
                            if item:getCategory()=="Container" and player:isEquipped(item)
                                or item:isItemType(ItemType.KEY_RING) or item:hasTag(ItemTag.KEY_RING) then
                                n=n+1
                                local btn=self.backpacks[n]
                                if not btn or btn.inventory~=item:getInventory() then return nil end
                                stamp[#stamp+1]=btn
                                stamp[#stamp+1]=item:getName()
                                stamp[#stamp+1]=item:getTex() or false
                                local visual, clothing = item:getVisual(),item:getClothingItem()
                                if visual and clothing then
                                    local tint=visual:getTint(clothing)
                                    stamp[#stamp+1]=tint:getRedFloat()
                                    stamp[#stamp+1]=tint:getGreenFloat()
                                    stamp[#stamp+1]=tint:getBlueFloat()
                                end
                            end
                        end
                        if n~=#self.backpacks then return nil end
                        for i,button in ipairs(self.backpacks) do
                            stamp[#stamp+1]=button
                            stamp[#stamp+1]=button:getX()
                            stamp[#stamp+1]=button:getY()
                            if self.getContainerSortPriority then
                                stamp[#stamp+1]=self:getContainerSortPriority(button.inventory,i) or false
                            end
                        end
                        return stamp
                    end
                    page.refreshBackpacks = function(self, ...)
                        local b=counting
                        if not b or not self.onCharacter or b.completed+1>=b.count then
                            if self.onCharacter then self.b42cfRail=nil end
                            return backpacks(self,...)
                        end
                        local prev=self.b42cfRail
                        local nextRail=prev and rail(self,b)
                        local same=nextRail and #prev==#nextRail
                        if same then
                            for i=1,#prev do if prev[i]~=nextRail[i] then same=false; break end end
                        end
                        if not same then
                            local result=backpacks(self,...)
                            self.b42cfRail=rail(self,b)
                            return result
                        end
                        b.rails=b.rails+1
                        ISHandCraftPanel.drawDirty=true
                        if ISBuildPanel then ISBuildPanel.drawDirty=true end
                        self.inventoryPane:hideButtons()
                        triggerEvent("OnRefreshInventoryWindowContainers",self,"begin")
                        triggerEvent("OnRefreshInventoryWindowContainers",self,"buttonsAdded")
                        local pane=self.inventoryPane
                        local ok, delta=false,false
                        if ISInventoryPane and pane.itemSortFunc
                            and (pane.itemSortFunc==ISInventoryPane.itemSortByNameInc
                              or pane.itemSortFunc==ISInventoryPane.itemSortByNameDesc)
                            and (not pane.searchText or pane.searchText=="")
                            and (not pane.searchCategoryText or pane.searchCategoryText=="")
                            and not pane:isMouseOver() then
                            ok,delta=pcall(tools.stacks,pane,b.view.player,b.recipe)
                        end
                        if ok and delta then
                            b.stacks=b.stacks+1
                            pane:updateScrollbars()
                            pane.inventory:setDrawDirty(false)
                            pane:updateWorldObjectHighlight()
                            pane.refreshContainerCount=((pane.refreshContainerCount or 0)+1)%10001
                        else
                            pane:refreshContainer()
                        end
                        self:refreshWeight()
                        self:updateItemCount()
                        triggerEvent("OnRefreshInventoryWindowContainers",self,"end")
                    end
                end
                page.updateItemCount = function(self, ...)
                    if counting and self.player == counting.view.player:getPlayerNum()
                        and (not isClient() or (getServerOptions and getServerOptions()
                        and getServerOptions():getInteger("ItemNumbersLimitPerContainer") == 0)) then
                        counting.counts = counting.counts + 1
                        return
                    end
                    return count(self, ...)
                end
            end
        end

        -- checkQueueList folds transfers into the running action. Watching the head covers
        -- those groups and directly following transfers without scanning every queued item.
        local function transferring(view)
            if not view.b42cfRegular then return false end
            local current = ISTimedActionQueue.getTimedActionQueue(view.player).queue[1]
            return current and current.character == view.player
                and (current.Type == "ISInventoryTransferAction" or current.b42cfPlanning)
        end
        local function hold(view)
            local pending = view.b42cfTransfers
            if not pending then
                pending = {}
                view.b42cfTransfers = pending
            end
            return pending
        end

        local function publish(batch, reason)
            local view = batch.view
            -- One ordinary final pass includes container validation, sort, selection and layout.
            local startMs = getTimestampMs()
            stop(view)
            local finalMs = math.max(0, getTimestampMs() - startMs)
            batch.executed = batch.executed + 1
            print("[B42CF Handcraft] player=" .. tostring(view.player:getPlayerNum())
                .. " count=" .. tostring(batch.count) .. " reason=" .. reason
                .. " prevented=" .. tostring(math.max(0, batch.requests - 1))
                .. " executed=" .. tostring(batch.executed)
                .. " maxCallbackMs=" .. tostring(batch.maxCallbackMs) .. " finalMs=" .. tostring(finalMs)
                .. " variants=" .. tostring(ready) .. " starts=" .. tostring(batch.starts)
                .. " countSkips=" .. tostring(batch.counts)
                .. " reused=" .. tostring(batch.reused) .. " poses=" .. tostring(batch.poses)
                .. " avatars=" .. tostring(batch.avatars) .. " stacks=" .. tostring(batch.stacks)
                .. " compact=" .. tostring(batch.short)
                .. " rails=" .. tostring(batch.rails) .. " merged=" .. tostring(batch.merged))
        end

        local function finish(batch, reason)
            local view = batch.view
            if view.b42cfBatch ~= batch then return end
            batch.closed = true
            batch.spare=nil
            if getPlayerInventory then
                local inv = getPlayerInventory(view.player:getPlayerNum())
                if inv then inv.b42cfRail=nil end
            end
            view.b42cfBatch = nil
            batch.control.b42cfBatch = nil
            if view.b42cfDragging or transferring(view) then
                local pending = hold(view)
                pending.batch, pending.reason = batch, reason
                return
            end
            view.b42cfTransfers = nil
            publish(batch, reason)
        end

        local function track(view, self, queue, first, last)
            -- The marker inserts ahead of unrelated actions, not necessarily at the queue tail.
            local count, lastIndex = 0, nil
            for i = first, last do
                local action = queue[i]
                if action.Type == "ISHandcraftAction" and action.character == self.player then
                    count, lastIndex = count + 1, i
                end
            end
            if count >= 2 and not self.b42cfBatch and not view.b42cfBatch then
                local batch = {view=view, control=self, count=count, last=queue[lastIndex],
                    tail=#queue-lastIndex, containers=queue[lastIndex].containers,
                    recipe=queue[lastIndex].craftRecipe, reused=0, poses=0, short=0, avatars=0, stacks=0,
                    rails=0, merged=0, starts=0, counts=0, requests=0, executed=0, completed=0, maxCallbackMs=0}
                self.b42cfBatch, view.b42cfBatch = batch, batch
                local function fetch() if not batch.closed then return batch end end
                for i = first, lastIndex do
                    local action = queue[i]
                    if action.Type == "ISHandcraftAction" and action.character == self.player then
                        action.b42cfSeries = fetch
                        local after = queue[i+1]
                        if ready and i<lastIndex and after and after.Type=="ISHandcraftAction"
                            and after.character==self.player and after.craftRecipe==action.craftRecipe
                            and after.isoObject==action.isoObject and after.actionScript==action.actionScript then
                            action.b42cfFollowing=fetch
                        end
                    end
                end
            end
            return count
        end

        local function enqueue(view, control, start, force, request)
            local player = control.player
            local quantity = control.allowBatchCraft and math.max(1,
                tonumber(control.entryBox:getInternalText()) or 1) or 1
            local marker = ISQueueActionsAction:new(player, nil)
            marker.b42cfPlanning = true
            -- Keep the UI and choices in upvalues, outside the networked action tables.
            local function prepare()
                local sources = ISInventoryPaneContextMenu.getContainers(player)
                local surface = ISEntityUI.FindCraftSurface(player, 2)
                local plan = tools.plan(request, sources, surface, force)
                if not plan then return false end
                -- beginAddingActions guarantees no callbacks run until the marker completes.
                -- Vanilla constructs pickups, crafts and returns using the same fresh sources.
                control.logic, control.craftTimes = plan, quantity
                start(control, force)
                return true
            end
            marker.start = function(self)
                local q = ISTimedActionQueue.getTimedActionQueue(player)
                local logic, times, returns = control.logic, control.craftTimes, control.returnToContainer
                self:beginAddingActions()
                local ok, planned = pcall(prepare)
                control.logic = logic
                local count = 0
                if ok and planned then count = track(view, control, q.queue, 2, self._numAddedActions + 1) end
                if count == 0 then
                    -- During beginAddingActions this removes only our own (partial) additions.
                    q:clearQueue()
                    control.craftTimes, control.returnToContainer = times, returns
                    if not ok then print("[B42CF Transfer] planning failed " .. tostring(planned)) end
                end
                self:endAddingActions()
                hold(view)
                print("[B42CF Transfer] player=" .. tostring(player:getPlayerNum())
                    .. " requested=" .. tostring(quantity) .. " queued=" .. tostring(count))
                -- Stock forceStop on an empty expansion would wipe all subsequent actions.
                self:forceComplete()
            end
            return ISTimedActionQueue.add(marker)
        end

        local function bind(view, control)
            local start = control.startHandcraft
            if not start or control.b42cfBound then return end
            control.b42cfBound = true
            control.startHandcraft = function(self, force, ...)
                if self ~= control or not view.recipePanel or view.recipePanel.craftControl ~= self then
                    return start(self, force, ...)
                end
                local q = ISTimedActionQueue.getTimedActionQueue(self.player)
                local queue = q.queue
                if queue[1] and ISQueueActionsAction and not q:isCurrentActionAddingOtherActions()
                    and self.logic and not self.logic:isCraftActionInProgress() then
                    local request = tools.remember(self.logic)
                    if request then
                        enqueue(view, self, start, force, request)
                        return
                    end
                end
                if view.b42cfBatch then return start(self, force, ...) end
                local first = #queue + 1
                local result = start(self, force, ...)
                if not self.b42cfBatch and self.craftTimes and self.craftTimes >= 2 then
                    track(view, self, queue, first, #queue)
                end
                return result
            end
        end

        -- Index heights once per data set. Never ask an offscreen recipe for its text,
        -- icons, favourites or skills merely to find the start of the visible range.
        local function bindRecipeRows(owner, view)
            local column = view.recipesPanel
            local panelList = column and column.recipeListPanel
            local list = panelList and panelList.recipeListPanel
            local draw = list and list.doDrawNode
            local before = list and list.prerender
            if not before or not list.getYScroll or not tools.stockRow or not tools.stockRow(draw)
                or not tools.stockRow(list.doDrawItem) or not tools.viewport or list.b42cfRecipeRows
                or list.player ~= view.player or list.logic ~= view.logic then return end
            local fast = tools.viewport(before)
            if not fast then return end
            list.b42cfRecipeRows = true
            local dispatch, group = list.doDrawItem, list.doDrawGroup
            local items, count, width, minimum, bar, headers, states, blocks, total, cursor
            local function changed(self, w, b)
                if self.items ~= items or #items ~= count or w ~= width or b ~= bar
                    or minimum ~= self.itemheight then return true end
                for i=1,#headers do
                    local node = headers[i]
                    if node:getExpandedState() ~= states[node] then return true end
                end
                return false
            end
            local function rebuild(self, w, b)
                local resize = width and (w ~= width or b ~= bar or minimum ~= self.itemheight)
                items, count, width, minimum, bar = self.items, #self.items, w, self.itemheight, b
                headers, states, blocks, total, cursor = {}, {}, {}, 0, 1
                local page, remaining = 0, 0
                for i=1,count do
                    local row = items[i]
                    if remaining == 0 then
                        page, remaining = page + 1, 64
                        blocks[page] = 0
                    end
                    remaining = remaining - 1
                    if resize then row.cachedHeight = nil end
                    local h = row.cachedHeight or minimum
                    if row.groupNode then
                        headers[#headers+1] = row.groupNode
                        states[row.groupNode] = row.groupNode:getExpandedState()
                    elseif row.node then
                        local parent = row.node:getParent()
                        if parent then
                            local state = states[parent]
                            if not state then
                                state = parent:getExpandedState()
                                headers[#headers+1] = parent
                                states[parent] = state
                            end
                            if state ~= CraftRecipeListNodeExpandedState.OPEN and
                                (state ~= CraftRecipeListNodeExpandedState.PARTIAL or not self:isCraftable(row.item)) then
                                h = 0
                            end
                        end
                    end
                    row.index, row.height = i, h
                    blocks[page] = blocks[page] + h
                    total = total + h
                end
            end
            local function paint(self, i, y, bg)
                local row = items[i]
                local h, alt = row.height, i % 2 == 0
                if alt and bg then self:drawRect(0,y,width,h-1,bg.r,bg.g,bg.b,bg.a) end
                local nextY = self:doDrawItem(y,row,alt)
                local delta = nextY - y - h
                if delta ~= 0 then
                    local page = math.floor((i-1)/64)+1
                    blocks[page] = blocks[page] + delta
                    total = total + delta
                    row.height = nextY - y
                end
                return nextY
            end
            list.b42cfDrawViewport = function(self, bg)
                local w, b = self:getWidth(), self.vscroll and self.vscroll:getWidth() or 0
                local started
                if changed(self,w,b) then
                    started = getTimestampMs()
                    rebuild(self,w,b)
                end
                local scroll, bottom = self:getYScroll(), self.height
                local page, y, visible = 1, 0, 0
                while blocks[page] and y + blocks[page] + scroll < 0 do
                    y, page = y + blocks[page], page + 1
                end
                local i = (page-1)*64+1
                while i <= count and y + scroll <= bottom do
                    local h = items[i].height
                    if h > 0 and y + h + scroll >= 0 then
                        y = paint(self,i,y,bg)
                        visible = visible + 1
                    else
                        y = y + h
                    end
                    i = i + 1
                end
                -- Only refine heights below the viewport, inside the existing stencil.
                -- No background thread may touch Lua, inventory, shaders or the draw buffer.
                cursor = math.max(cursor,i)
                local warmed, endAt = 0, math.min(count,cursor+31)
                while cursor <= endAt and warmed < 8 do
                    local row = items[cursor]
                    if row.height > 0 and not row.cachedHeight then
                        paint(self,cursor,bottom-scroll+1,nil)
                        warmed = warmed + 1
                    end
                    cursor = cursor + 1
                end
                self.listHeight = total
                if started and count >= 100 then
                    print("[B42CF Rows] entries=" .. tostring(count) .. " visible=" .. tostring(visible)
                        .. " warmed=" .. tostring(warmed) .. " firstMs=" .. tostring(getTimestampMs()-started))
                end
                return total
            end
            list.prerender = function(self, ...)
                if self == list and view.b42cfDragging then
                    view.b42cfDuringDrag = (view.b42cfDuringDrag or 0) + 1
                    return
                end
                if self ~= list or not column.recipeListMode or owner.handCraftPanel ~= view
                    or panelList.recipeListPanel ~= list or self.player ~= view.player or self.logic ~= view.logic
                    or self.doDrawNode ~= draw or self.doDrawItem ~= dispatch or self.doDrawGroup ~= group then
                    items = nil
                    return before(self, ...)
                end
                return fast(self, ...)
            end
        end

        -- Redirect only this top-level handcraft window. Keep the native mouse handlers for
        -- positioning and capture. The child tree is paused once and restored on every exit.
        local function bindDrag(owner, view)
            local down, up, outside = owner.onMouseDown, owner.onMouseUp, owner.onMouseUpOutside
            local before, after, updateWindow, close = owner.prerender, owner.render, owner.update, owner.close
            if not tools.newDrag or not owner.javaObject or not down or not up or not outside
                or not before or not after or not updateWindow or not close then return end
            local snapshot = tools.newDrag()
            local draws, outlines = 0, 0
            local function thaw()
                if not view.b42cfDragging then return end
                snapshot("resume")
                view.b42cfDragging = nil
                owner.moving = false
                print("[B42CF Drag] player=" .. tostring(view.player:getPlayerNum())
                    .. " replays=" .. tostring(draws) .. " outlines=" .. tostring(outlines)
                    .. " listPasses=" .. tostring(view.b42cfDuringDrag or 0)
                    .. (outlines > 0 and (" reason=" .. tostring(snapshot("reason"))) or ""))
                view.b42cfDuringDrag = nil
                draws, outlines = 0, 0
            end
            owner.onMouseDown = function(self, ...)
                local result = down(self, ...)
                if self.moving and not view.b42cfDragging and self.handCraftPanel == view then
                    view.b42cfDragging = snapshot("pause", self.javaObject)
                end
                return result
            end
            owner.onMouseUp = function(self, ...)
                thaw()
                return up(self, ...)
            end
            owner.onMouseUpOutside = function(self, ...)
                thaw()
                return outside(self, ...)
            end
            owner.close = function(self, ...)
                thaw()
                return close(self, ...)
            end
            owner.update = function(self, ...)
                if view.b42cfDragging then
                    if self.moving and self:getIsVisible() and (not isMouseButtonDown or isMouseButtonDown(0)) then
                        return true
                    end
                    thaw()
                end
                return updateWindow(self, ...)
            end
            owner.prerender = function(self, ...)
                if view.b42cfDragging then
                    if self.stayOnSplitScreen then self:stayOnSplitScreen() end
                    if snapshot("replay", self.javaObject) then
                        draws = draws + 1
                    else
                        -- Never re-execute an opaque mod drawer, shader or pending callback.
                        outlines = outlines + 1
                        self:drawRect(0,0,self.width,self.height,0.65,0.08,0.08,0.08)
                        self:drawRectBorder(0,0,self.width,self.height,0.9,0.6,0.6,0.6)
                    end
                    return
                end
                snapshot("begin", self.javaObject)
                return before(self, ...)
            end
            owner.render = function(self, ...)
                if view.b42cfDragging then return end
                local result = after(self, ...)
                snapshot("finish", self.javaObject)
                return result
            end
        end


        window.createChildren = function(self, ...)
            local result = create(self, ...)
            local view = self.handCraftPanel
            local recipes = view and view.recipePanel
            if self.Type ~= "ISHandcraftWindow" or (self.queryOverride and self.queryOverride ~= "*")
                or not recipes or view.craftBench or view.player ~= self.player then return result end

            view.b42cfRegular = true
            bindRecipeRows(self, view)
            bindDrag(self, view)
            -- Vanilla may open without a selection and replaces the control on recipe changes.
            -- Follow only this window's recipe panel, never the shared class or its other users.
            local function bindCurrent()
                local control = recipes.craftControl
                if control and view.recipePanel == recipes and control.player == view.player
                    and control.logic == view.logic then
                    bind(view, control)
                end
            end
            local rebuild = recipes.createDynamicChildren
            if rebuild and not recipes.b42cfWatching then
                recipes.b42cfWatching = true
                recipes.createDynamicChildren = function(panelInstance, ...)
                    local built = rebuild(panelInstance, ...)
                    if panelInstance == recipes then bindCurrent() end
                    return built
                end
            end
            bindCurrent()
            return result
        end

        -- Registered by ISHandCraftPanel:new. Never suppress the logic event or other listeners.
        panel.onStopCraft = function(self, ...)
            local batch = self.b42cfBatch
            if not batch then
                if self.b42cfDragging or transferring(self) then hold(self).stopped = true; return end
                self.b42cfTransfers = nil
                return stop(self, ...)
            end
            batch.requests = batch.requests + 1
        end

        -- The normal handcraft panel can query its recipes twice in Show All.
        -- Use only the final setter if the registered method is still the stock method.
        local showAll = tools.variant and tools.variant(refresh,"refreshRecipeList")
        local callback, containers = panel.onUpdateRecipeList, panel.updateContainers
        local append = ISScrollingListBox and ISScrollingListBox.addItem
        local bulk = append and tools.variant and tools.variant(append,"addItem")
        local function populate(self,...)
            local column = self.recipesPanel
            local parent = column and column.recipeListMode and column.recipeListPanel
            local list = parent and parent.recipeListPanel
            if not bulk or not list or self.craftBench or list.player ~= self.player or list.logic ~= self.logic
                or not (self.b42cfRegular or self.recipeQuery == "InHandCraft;AnySurfaceCraft")
                or list.addItem ~= append or not tools.stockRow or not tools.stockRow(list.addGroup)
                or tools.ownAdd(list) then return callback(self,...) end
            -- Stock setDataList clears the list before appending. Preserve node construction,
            -- menu callbacks and selection. Publish one scroll extent after the entire append.
            local old = list.items
            list.addItem = bulk
            local ok,result = pcall(callback,self,...)
            if list.addItem == bulk then list.addItem = nil end
            if not ok then error(result) end
            if old ~= list.items then list:setScrollHeight(list.count * list.itemheight) end
            return result
        end
        if callback and containers then
            panel.onUpdateRecipeList = function(self,...)
                if self.b42cfDragging then
                    hold(self).force = true
                    return
                end
                local timing = self.b42cfTiming
                if not timing then return populate(self,...) end
                local t = getTimestampMs()
                local result = populate(self,...)
                timing.callback = timing.callback + (getTimestampMs()-t)
                timing.calls = timing.calls + 1
                return result
            end
            panel.updateContainers = function(self,...)
                local timing = self.b42cfTiming
                if not timing then return containers(self,...) end
                local t = getTimestampMs()
                local result = containers(self,...)
                timing.containers = timing.containers + (getTimestampMs()-t)
                timing.changed = result
                return result
            end
        end
        local function measuredRefresh(self,force,...)
            if self.craftBench or not (self.b42cfRegular or self.recipeQuery == "InHandCraft;AnySurfaceCraft") then
                return refresh(self,force,...)
            end
            local fn = (self.seeAllRecipe and showAll) or refresh
            if not callback or not containers or self.b42cfTiming then return fn(self,force,...) end
            local timing = {containers=0,callback=0,calls=0}
            self.b42cfTiming = timing
            local t = getTimestampMs()
            local ok,result = pcall(fn,self,force,...)
            local elapsed = getTimestampMs()-t
            self.b42cfTiming = nil
            if not ok then error(result) end
            if timing.changed or force or elapsed >= 10 then
                print("[B42CF Refresh] player=" .. tostring(self.player:getPlayerNum())
                    .. " all=" .. tostring(self.seeAllRecipe) .. " singleQuery=" .. tostring(fn == showAll)
                    .. " totalMs=" .. tostring(elapsed) .. " containersMs=" .. tostring(timing.containers)
                    .. " callbackMs=" .. tostring(timing.callback) .. " callbacks=" .. tostring(timing.calls)
                    .. " remainingMs=" .. tostring(math.max(0,elapsed-timing.containers-timing.callback)))
            end
            return result
        end

        panel.refreshRecipeList = function(self, force, ...)
            if self.b42cfDragging then
                local pending = hold(self)
                pending.force = pending.force or force
                return
            end
            local batch = self.b42cfBatch
            if not force and not batch and transferring(self) then
                hold(self)
                return
            end
            if not batch or force then return measuredRefresh(self, force, ...) end
            batch.requests = batch.requests + 1
        end

        -- Keep the class method identity used by Inventory Sync Fix. Vanilla calls cancel AND
        -- complete on abort, and may already have started the next action before complete.
        widget.onHandcraftActionComplete = function(self, ...)
            local batch, remaining = self.b42cfBatch, self.craftTimes
            local startMs = batch and getTimestampMs()
            local result = complete(self, ...)
            if batch then
                batch.completed = batch.completed + 1
                if not remaining then
                    finish(batch, "cancel")
                elseif batch.completed >= batch.count or not self.craftTimes then
                    finish(batch, "complete")
                else
                    -- Queued actions share this live Java list. Refresh membership only, leaving
                    -- all item selection, consumption and per-action validation to the game.
                    local current = batch.containers or self.logic:getContainers()
                    local fresh = ISInventoryPaneContextMenu.getContainers(self.player)
                    if fresh and current and fresh ~= current then
                        local changed = current:size() ~= fresh:size()
                        if not changed then
                            for i = 0, fresh:size() - 1 do
                                if current:get(i) ~= fresh:get(i) then changed = true; break end
                            end
                        end
                        if changed then
                            current:clear()
                            for i = 0, fresh:size() - 1 do current:add(fresh:get(i)) end
                        end
                    end
                    batch.maxCallbackMs = math.max(batch.maxCallbackMs, getTimestampMs() - startMs)
                end
            end
            return result
        end

        panel.update = function(self, ...)
            if self.b42cfDragging then return end
            local batch = self.b42cfBatch
            if not batch then
                if transferring(self) then
                    hold(self)
                    return ISPanel.update(self)
                end
                local pending = self.b42cfTransfers
                if pending and not self.logic:isCraftActionInProgress() then
                    self.b42cfTransfers = nil
                    if pending.batch then publish(pending.batch, pending.reason)
                    elseif pending.stopped then stop(self)
                    elseif pending.force then measuredRefresh(self,true)
                    else
                        -- Re-run the ordinary setContainers gate even if another local player
                        -- already consumed the shared dirty flag. No forced recipe query.
                        self.updateTimer = 0
                        ISHandCraftPanel.drawDirty = true
                    end
                end
                return update(self, ...)
            end
            local queue = ISTimedActionQueue.getTimedActionQueue(self.player)
            local current = queue.queue[1]
            -- The normal queue needs neither a Lua/Java lookup nor a linear search.
            if current and queue.queue[#queue.queue - batch.tail] == batch.last then
                return ISPanel.update(self)
            end
            local active = currentAction(self.logic)
            if current and (current == active or queue:indexOf(batch.last) > 0) then
                return ISPanel.update(self)
            end
            -- resetQueue can discard an unstarted tail without any action callback.
            if active and active.Type == "ISHandcraftAction" and active.character == self.player
                and queue:indexOf(active) < 0 then
                self.logic:stopCraftAction(true)
            end
            batch.control.craftTimes = nil
            finish(batch, "queue")
            return update(self, ...)
        end
        panel.b42cfBatchInstalled = true
        return true, "installed"
        """;
}
