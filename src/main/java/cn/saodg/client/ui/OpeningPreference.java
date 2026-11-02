package cn.saodg.client.ui;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** 跳过动画: the player's saved choice to play the quick chest opening. Off by default; backed by SAODG's client config. */
public final class OpeningPreference {
    private final BooleanSupplier read; private final Consumer<Boolean> write;
    public OpeningPreference(BooleanSupplier read, Consumer<Boolean> write) { this.read = read; this.write = write; }
    public boolean quick() { return read.getAsBoolean(); }
    /** Flips the tick and saves it; returns the new value. */
    public boolean toggle() { boolean next = !read.getAsBoolean(); write.accept(next); return next; }
}
