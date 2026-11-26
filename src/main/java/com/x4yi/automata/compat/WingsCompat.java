package com.x4yi.automata.compat;

import net.minecraftforge.fml.common.Loader;

public final class WingsCompat {

    private static final String MOD_ID = "wings";
    private static volatile Boolean cachedLoaded;

    private WingsCompat() {}

    public static boolean isLoaded() {
        Boolean cached = cachedLoaded;
        if (cached != null) {
            return cached;
        }
        boolean loaded;
        try {
            loaded = Loader.isModLoaded(MOD_ID);
        } catch (Throwable ignored) {
            loaded = false;
        }
        cachedLoaded = loaded;
        return loaded;
    }
}
