package com.x4yi.automata.compat.flight;

import net.minecraft.item.ItemStack;

import com.x4yi.automata.entity.EntityAutomaton;

public interface IFlightProvider {

    String getId();

    boolean isAvailable();

    boolean isFlightItem(ItemStack stack);

    ItemStack findUsableFlightStack(EntityAutomaton bot);

    boolean canFly(EntityAutomaton bot, ItemStack stack);

    boolean canSafeLand(EntityAutomaton bot, ItemStack stack);

    void applyFlightImpulse(
            EntityAutomaton bot,
            ItemStack stack,
            float yawDeg,
            float pitchDeg,
            float moveForward);

    void applySlowDescent(EntityAutomaton bot, ItemStack stack);

    float computeEquilibriumPitchDeg(ItemStack stack, float moveForward);

    float getFlightExhaustionPerTick(ItemStack stack);

    float getGlideExhaustionPerTick(ItemStack stack);

    void tickDurabilityWear(EntityAutomaton bot, ItemStack stack, boolean activeThrust, double distanceMoved);

    default void onEntityRemoved(EntityAutomaton bot) {}
}
