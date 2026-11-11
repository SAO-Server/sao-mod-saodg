package cn.saodg.client;

import cn.saodg.client.view.ScreenUi;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.contents.TranslatableContents;
import java.util.ArrayList;
import java.util.Arrays;

/** Fail a visual fixture if it silently uses fallback rendering or overlaps native action hitboxes. */
final class UiPreviewAssertions {
    static void painter(ScreenUi.Surface surface) {
        if (!ScreenUi.registered(surface) || ScreenUi.failures().containsKey(surface)) {
            throw new AssertionError("Preview painter unavailable: " + surface + " " + ScreenUi.failures());
        }
    }
    static void actions(Screen screen, String... keys) {
        var selected = new ArrayList<AbstractWidget>();
        for (var child : screen.children()) {
            if (child instanceof AbstractWidget widget && widget.visible
                    && widget.getMessage().getContents() instanceof TranslatableContents text
                    && Arrays.asList(keys).contains(text.getKey())) {
                if (widget.getX() < 0 || widget.getY() < 0 || widget.getX() + widget.getWidth() > screen.width
                        || widget.getY() + widget.getHeight() > screen.height) { throw new AssertionError("Action outside viewport: " + text.getKey()); }
                for (var other : selected) {
                    if (widget.getX() < other.getX() + other.getWidth() && widget.getX() + widget.getWidth() > other.getX()
                            && widget.getY() < other.getY() + other.getHeight() && widget.getY() + widget.getHeight() > other.getY()) {
                        throw new AssertionError("Overlapping native actions: " + widget.getMessage() + " / " + other.getMessage());
                    }
                }
                selected.add(widget);
            }
        }
    }
    private UiPreviewAssertions() {}
}
