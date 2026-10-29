// priority: -30
// Older server exports contain NPCs but omit their shared UI dependencies.
// Resolve after the existing wallet (-20); a complete pack keeps its own hub/shop.
(function () {
    var ui = global.saoUI;
    if (!ui || !ui.routes || typeof ui.registerPage !== 'function') return;
    if (!ui.routes.shop && typeof global.saoWalletShop === 'function') {
        ui.registerPage('shop', function (player) {
            global.saoWalletShop(player);
            return null;
        });
    }
    if (ui.routes.hub) return;
    function buildHub(player) {
        var gui = new ui.ChestMenuData(player, Text.translate('saodg.pack_navigation.title'), 3);
        gui.playerSlots = true;
        gui.capturedInventory = player.getInventory();
        ui.icon(gui, 4, 0, Item.of('minecraft:nether_star'), Text.translate('saodg.pack_navigation.services'));
        if (ui.routes.npc) {
            ui.button(gui, 2, 1, Item.of('minecraft:book'), Text.translate('saodg.pack_navigation.npc'), function () { ui.open(player, 'npc'); });
        }
        if (ui.routes.shop) {
            ui.button(gui, 3, 1, Item.of('minecraft:emerald'), Text.translate('saodg.pack_navigation.shop'), function () { ui.open(player, 'shop'); });
        }
        if (typeof global.saoWalletShow === 'function') {
            ui.button(gui, 4, 1, Item.of('minecraft:gold_nugget'), Text.translate('saodg.pack_navigation.wallet'), function () {
                player.closeContainer();
                global.saoWalletShow(player);
            });
        }
        ui.button(gui, 5, 1, Item.of('minecraft:iron_sword'), Text.translate('saodg.pack_navigation.dungeon'), function () {
            player.closeContainer();
            // Use only this player's command source; never the console's permissions.
            var server = player.getServer();
            server.getCommands().performPrefixedCommand(player.createCommandSourceStack(), 'saodg party');
        });
        ui.button(gui, 4, 2, Item.of('minecraft:barrier'), Text.translate('saodg.pack_navigation.close'), function () { player.closeContainer(); });
        return gui;
    }
    ui.registerPage('hub', buildHub);
    if (!ui.routes.home) ui.registerPage('home', buildHub);
    console.info('[SAODG navigation] installed legacy server hub using existing NPC and wallet services');
})();
