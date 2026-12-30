-- Match the occupied weight used by hasRoomFor and getFreeCapacity. Lua's
-- normal decimal formatting alone can disagree at a half-cent boundary.
local function installCapacityDisplay(page, clean)
    local loadWeight = page.loadWeight
    local correct = ItemContainer and ItemContainer.floatingPointCorrection
    if loadWeight and correct then
        page.loadWeight = function(container, ...)
            local value = loadWeight(container, ...)
            if type(value) == "number" then return correct(value) end
            return value
        end
    end

    local addButton = page.addContainerButton
    local show = ConsoleFixesCapacityTooltip
    if clean and show and addButton then
        page.addContainerButton = function(self, container, texture, name, tooltip, ...)
            if tooltip and container then
                local handled, button = show(addButton, container.getCapacityWeight, self,
                        container, texture, name, tooltip, ...)
                if handled then return button end
            end
            return addButton(self, container, texture, name, tooltip, ...)
        end
    end
end

-- The original UI still sorts, filters, checks capacity and queues each transfer.
local function install()
    local drag, page = ISInventoryPaneDraggedItems, ISInventoryPage
    local run = ConsoleFixesBagPass
    if not run or not drag or not page or not ISInventoryTransferAction or drag.consoleFixesBagPass then return end
    -- CleanUI replaces both classes. Wait for its pane and container rail to be ready.
    local mods = getActivatedMods()
    if not mods then return end
    local clean = mods:contains("CleanUI")
    if clean and (not ISInventoryPane or not ISInventoryPane.cleanUISaveColumnPersistence
            or not page.cleanUISyncContainerRailToPane) then return end

    local update, drop = drag.update, page.dropItemsInContainer
    local canPutIn, newAction = page.canPutIn, ISInventoryTransferAction.new
    if not update or not drop or not canPutIn or not newAction then return end
    installCapacityDisplay(page, clean)

    drag.update = function(self)
        local pane = self.inventoryPane
        local inv = pane and getPlayerInventory(pane.player)
        local button = inv and inv.mouseOverButton
        local target = button and button.inventory
        if target and (self.mouseOverContainer ~= target or self.mouseOverWhat ~= "button"
                or self.mouseOverItemCount ~= target:getItems():size()) then
            local player = getSpecificPlayer(pane.player)
            if player and pane.inventory == player:getInventory()
                    and run(target, player, update, self, update, self, newAction, button, target.hasRoomFor) then
                return
            end
        end
        return update(self)
    end

    page.dropItemsInContainer = function(self, button)
        if button and button.inventory and self.mouseOverButton == button and self.inventoryPane and ISMouseDrag and ISMouseDrag.dragging then
            local player = getSpecificPlayer(self.player)
            if player and self.inventoryPane.inventory == player:getInventory() then
                local handled, result = run(button.inventory, player, drop, self, update,
                        self.inventoryPane.draggedItems, newAction, button, button.inventory.hasRoomFor)
                if handled then return result end
            end
        end
        return drop(self, button)
    end
    drag.consoleFixesBagPass = true
end

Events.OnGameStart.Add(install)
Events.OnCreatePlayer.Add(install)
