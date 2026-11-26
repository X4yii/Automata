package com.x4yi.automata.compat.flight;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.annotation.Nullable;

import net.minecraft.item.ItemStack;

import com.x4yi.automata.entity.EntityAutomaton;

public final class FlightProviderRegistry {

    public record ActiveFlight(IFlightProvider provider, ItemStack stack) {}

    private static final List<IFlightProvider> PROVIDERS = new CopyOnWriteArrayList<>();
    private static volatile boolean initialized;
    private static volatile boolean anyAvailable;

    private FlightProviderRegistry() {}

    public static void init() {
        if (!initialized) {
            synchronized (FlightProviderRegistry.class) {
                if (!initialized) {
                    registerInternal(WingsFlightProvider.INSTANCE);
                    initialized = true;
                }
            }
        }
        refreshAvailability();
    }

    public static void registerProvider(IFlightProvider provider) {
        if (provider == null) {
            return;
        }
        ensureInitialized();
        registerInternal(provider);
        refreshAvailability();
    }

    private static void registerInternal(IFlightProvider provider) {
        for (IFlightProvider existing : PROVIDERS) {
            if (existing.getId().equals(provider.getId())) {
                return;
            }
        }
        PROVIDERS.add(provider);
    }

    private static void ensureInitialized() {
        if (!initialized) {
            init();
        }
    }

    public static void refreshAvailability() {
        boolean found = false;
        for (IFlightProvider provider : PROVIDERS) {
            if (provider.isAvailable()) {
                found = true;
                break;
            }
        }
        anyAvailable = found;
    }

    public static boolean hasAnyProvider() {
        ensureInitialized();
        return anyAvailable;
    }

    public static boolean isFlightItem(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !hasAnyProvider()) {
            return false;
        }
        for (IFlightProvider provider : PROVIDERS) {
            if (provider.isAvailable() && provider.isFlightItem(stack)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public static ActiveFlight findActiveFlight(EntityAutomaton bot) {
        if (bot == null || !hasAnyProvider()) {
            return null;
        }
        ActiveFlight fallbackLandOnly = null;
        for (IFlightProvider provider : PROVIDERS) {
            if (!provider.isAvailable()) {
                continue;
            }
            ItemStack stack = provider.findUsableFlightStack(bot);
            if (!stack.isEmpty()) {
                if (provider.canFly(bot, stack)) {
                    return new ActiveFlight(provider, stack);
                }
                if (fallbackLandOnly == null) {
                    fallbackLandOnly = new ActiveFlight(provider, stack);
                }
            }
        }
        return fallbackLandOnly;
    }

    public static boolean hasUsableFlight(EntityAutomaton bot) {
        return findActiveFlight(bot) != null;
    }

    public static boolean canFly(EntityAutomaton bot) {
        if (bot == null || bot.isRiding() || bot.isInWater() || bot.isInLava()) {
            return false;
        }
        ActiveFlight active = findActiveFlight(bot);
        return active != null && active.provider().canFly(bot, active.stack());
    }

    public static boolean canSafeLand(EntityAutomaton bot) {
        if (bot == null || bot.isRiding() || bot.isInWater() || bot.isInLava()) {
            return false;
        }
        ActiveFlight active = findActiveFlight(bot);
        return active != null && active.provider().canSafeLand(bot, active.stack());
    }

    public static float computeEquilibriumPitchDeg(@Nullable EntityAutomaton bot, float moveForward) {
        ensureInitialized();
        ActiveFlight active = findActiveFlight(bot);
        if (active != null) {
            return active.provider().computeEquilibriumPitchDeg(active.stack(), moveForward);
        }
        for (IFlightProvider provider : PROVIDERS) {
            if (provider.isAvailable()) {
                return provider.computeEquilibriumPitchDeg(ItemStack.EMPTY, moveForward);
            }
        }
        return WingsFlightProvider.computeAnalyticEquilibriumPitchDeg(moveForward);
    }

    public static void onEntityRemoved(EntityAutomaton bot) {
        if (bot == null || !hasAnyProvider()) {
            return;
        }
        for (IFlightProvider provider : PROVIDERS) {
            if (provider.isAvailable()) {
                provider.onEntityRemoved(bot);
            }
        }
    }
}
