// priority: 100
// Unified SAO UI framework: page routing, chest-menu builders, HUD helpers.
// Loads before all UI feature scripts. No load-time dependency on wallet/catalog.

(function () {
  var ChestMenuData = Java.loadClass('dev.latvian.mods.kubejs.gui.chest.ChestMenuData');
  var CustomChestMenu = Java.loadClass('dev.latvian.mods.kubejs.gui.chest.CustomChestMenu');
  var SimpleMenuProvider = Java.loadClass('net.minecraft.world.SimpleMenuProvider');

  var UI = {
    routes: {},
    ChestMenuData: ChestMenuData,
    CustomChestMenu: CustomChestMenu,
    SimpleMenuProvider: SimpleMenuProvider
  };

  // Register a page builder: builder(player) -> ChestMenuData
  UI.registerPage = function (id, builder) {
    UI.routes[String(id)] = builder;
    return UI;
  };

  // Open an already-built ChestMenuData on the player's screen.
  UI.openGui = function (player, gui) {
    if (!gui) return;
    if (global.saoCommerceUI) global.saoCommerceUI.cancelInput(player);
    try {
      player.openMenu(new SimpleMenuProvider(function (id, inventory, who) {
        return new CustomChestMenu(id, gui);
      }, gui.title));
    } catch (err) {
      console.error('[SAO UI openGui] ' + err);
    }
  };

  // Open a registered page by id.
  UI.open = function (player, pageId) {
    var id = String(pageId || 'hub');
    var builder = UI.routes[id];
    if (!builder) {
      player.tell(Text.red('[SAO] 未知界面：' + id));
      return;
    }
    try {
      UI.openGui(player, builder(player));
    } catch (err) {
      console.error('[SAO UI open ' + id + '] ' + err);
      player.tell(Text.red('[SAO] 界面打开失败：' + err));
    }
  };

  // Read the virtual wallet balance without mutating the player NBT.
  UI.balance = function (player) {
    try {
      var root = player.getPersistentData();
      if (!root.contains('PlayerPersisted')) return 0;
      var data = root.getCompound('PlayerPersisted');
      if (!data.contains('sao_kol_balance')) return 0;
      return Number(data.getInt('sao_kol_balance'));
    } catch (err) {
      return 0;
    }
  };

  UI.onlineCount = function (server) {
    if (!server || !server.players) return 0;
    try {
      return server.players.length || server.players.size() || 0;
    } catch (err) {
      return 0;
    }
  };

  // Reset then re-add a slot; safe replacement of an existing button.
  UI.button = function (gui, x, y, item, title, cb) {
    try {
      var slot = gui.getSlot(x, y);
      if (slot) slot.resetClickHandlers();
      gui.button(x, y, item, title || Text.of(''), cb || function () {});
    } catch (err) {
      console.error('[SAO UI button] ' + err);
    }
  };

  // Non-interactive icon.
  // Attach the native right-click handler without replacing the left action.
  UI.rightClick = function (gui, x, y, cb) {
    gui.getSlot(x, y).setRightClicked(cb);
  };

  UI.icon = function (gui, x, y, item, title) {
    UI.button(gui, x, y, item, title || Text.of(''), function () {});
  };

  // Player-side HUD overlay helper (separate key per id to coexist with wallet HUD).
  UI.paint = function (player, id, cfg) {
    try {
      var obj = {};
      obj[id] = cfg;
      player.paint(obj);
    } catch (err) {
      console.error('[SAO UI paint] ' + err);
    }
  };

  // Run a command as the player. Prefers KubeJS wrap, falls back to vanilla.
  UI.runCommand = function (player, command) {
    try {
      if (typeof player.performCommand === 'function') {
        player.performCommand(String(command));
        return;
      }
      var server = player.getServer();
      if (server && server.getCommands) {
        var src = (typeof player.createCommandSourceStack === 'function')
          ? player.createCommandSourceStack()
          : server.createCommandSourceStack();
        server.getCommands().performPrefixedCommand(src, String(command));
      }
    } catch (err) {
      console.error('[SAO UI runCommand] ' + err);
    }
  };

  global.saoUI = UI;
  console.info('[SAO UI] framework ready');
})();

// A minimal built-in "about" page so the framework can be tested immediately.
global.saoUI.registerPage('about', function (player) {
  var gui = new global.saoUI.ChestMenuData(player, Text.of('SAO 主城 · 关于'), 3);
  gui.playerSlots = true;
  gui.capturedInventory = player.getInventory();
  var lines = [
    '[ SAO 主城 UI 系统 ]',
    '主页 Hub / 商城 / 交易 / 拍卖行',
    'NPC 交互 / 珂尔虚拟钱包',
    '命令：/sao [shop|trade|auction|npc]',
    '感谢游玩'
  ];
  for (var i = 0; i < lines.length; i++) {
    global.saoUI.icon(gui, i % 9, Math.floor(i / 9), Item.of('minecraft:paper'), Text.of(lines[i]));
  }
  global.saoUI.button(gui, 0, 2, Item.of('minecraft:nether_star'), Text.of('返回主页'), function () {
    global.saoUI.open(player, 'hub');
  });
  return gui;
});

// Central /sao command. Page builders are resolved lazily at runtime.
ServerEvents.commandRegistry(function (event) {
  var C = event.commands;
  var root = C.literal('sao').executes(function (ctx) {
    var p = ctx.source.getPlayer();
    if (!p) { ctx.source.sendSuccess(Text.of('[SAO] 请以玩家身份执行 /sao <page>'), false); return 1; }
    global.saoUI.open(p, 'hub');
    return 1;
  });
  var pages = ['shop', 'trade', 'auction', 'npc', 'hub', 'about'];
  for (var i = 0; i < pages.length; i++) {
    (function (page) {
      root.then(C.literal(page).executes(function (ctx) {
        var p = ctx.source.getPlayer();
        if (p) global.saoUI.open(p, page);
        return 1;
      }));
    })(pages[i]);
  }
  event.register(root);
});
