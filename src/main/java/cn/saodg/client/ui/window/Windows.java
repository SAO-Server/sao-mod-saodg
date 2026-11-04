package cn.saodg.client.ui.window;

import cn.saodg.client.view.ScreenUi;

/** SAODG's own windows on its four screen hosts. A painter that fails hands its host back to the native path. */
public final class Windows {
    public static void install() {
        ScreenUi.register(ScreenUi.Surface.DUNGEON, DungeonWindow::new);
        ScreenUi.register(ScreenUi.Surface.REWARD_CHEST, ChestWindow::new);
        ScreenUi.register(ScreenUi.Surface.DISPLAY, ignored -> new DisplayWindow());
        ScreenUi.register(ScreenUi.Surface.ADMIN, AdminWindow::new);
    }
    private Windows() {}
}
