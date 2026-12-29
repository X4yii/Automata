package com.x4yi.automata.api;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.item.ItemTool;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.MinecraftForge;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.ai.jobs.AdaptiveThreatAnalyzer;
import com.x4yi.automata.ai.jobs.AggressiveGuardJob;
import com.x4yi.automata.ai.jobs.CombatJobSupport;
import com.x4yi.automata.ai.jobs.CourierJob;
import com.x4yi.automata.ai.jobs.ExcavationJob;
import com.x4yi.automata.ai.jobs.FarmerJob;
import com.x4yi.automata.ai.jobs.GuardJob;
import com.x4yi.automata.ai.jobs.IdleJob;
import com.x4yi.automata.ai.jobs.LumberjackJob;
import com.x4yi.automata.ai.jobs.MineJob;
import com.x4yi.automata.ai.jobs.RoamJob;
import com.x4yi.automata.ai.jobs.TunnelJob;
import com.x4yi.automata.movement.MovementPace;

public final class AutomataAPI {

    private static final AutomatonJobRegistry JOB_REGISTRY = new AutomatonJobRegistry();
    private static volatile boolean initialized;
    private static volatile boolean registerEventFired;

    private AutomataAPI() {
    }

    public static AutomatonJobRegistry getJobRegistry() {
        ensureBuiltInsRegistered();
        return JOB_REGISTRY;
    }

    @Nullable
    public static JobDescriptor getJob(ResourceLocation id) {
        return getJobRegistry().get(id);
    }

    public static List<JobDescriptor> getAllJobs() {
        return getJobRegistry().getAll();
    }

    public static synchronized void initialize() {
        ensureBuiltInsRegistered();
        fireJobRegisterEvent();
    }

    public static synchronized void fireJobRegisterEvent() {
        ensureBuiltInsRegistered();
        if (registerEventFired) {
            return;
        }
        registerEventFired = true;
        MinecraftForge.EVENT_BUS.post(new AutomataJobRegisterEvent(JOB_REGISTRY));
    }

    public static AutomatonAIContext requireInternalContext(@Nullable IAutomatonContext ctx) {
        if (ctx instanceof AutomatonAIContext internal) {
            return internal;
        }
        throw new IllegalArgumentException(
                "Expected internal AutomatonAIContext, got " + (ctx == null ? "null" : ctx.getClass().getName()));
    }

    public static void engageTarget(IAutomatonContext ctx, EntityLivingBase target, boolean urgent) {
        CombatJobSupport.engageTarget(requireInternalContext(ctx), target, urgent);
    }

    public static void escortOwnerOrAnchor(
            IAutomatonContext ctx,
            @Nullable EntityPlayer owner,
            @Nullable BlockPos anchor,
            boolean urgent) {
        CombatJobSupport.escortOwnerOrAnchor(requireInternalContext(ctx), owner, anchor, urgent);
    }

    public static boolean isValidCombatCandidate(IAutomatonContext ctx, EntityLivingBase candidate) {
        return CombatJobSupport.isValidCombatCandidate(requireInternalContext(ctx), candidate);
    }

    public static void registerThreatTraitDetector(AdaptiveThreatAnalyzer.ThreatTraitDetector detector) {
        AdaptiveThreatAnalyzer.registerTraitDetector(detector);
    }

    public static synchronized void ensureBuiltInsRegistered() {
        if (initialized) {
            return;
        }
        registerBuiltIn(JobDescriptor.builder(AutomatonBuiltInJobs.IDLE, IdleJob::new)
                .movementPace(MovementPace.NORMAL).logisticsEligible(false).usesChests(false, false));
        registerBuiltIn(JobDescriptor.builder(AutomatonBuiltInJobs.EXCAVATION, ExcavationJob::new)
                .movementPace(MovementPace.NORMAL).logisticsEligible(true).toolMatcher(EquipmentSelector::isExcavationTool)
                .usesArea(true, true).usesChests(true, false).hasCompletionBehavior(true));
        registerBuiltIn(JobDescriptor.builder(AutomatonBuiltInJobs.MINE, MineJob::new)
                .movementPace(MovementPace.NORMAL).logisticsEligible(true).toolMatcher(EquipmentSelector::isPickaxe)
                .usesArea(false, false).usesChests(true, false));
        registerBuiltIn(JobDescriptor.builder(AutomatonBuiltInJobs.LUMBERJACK, LumberjackJob::new)
                .movementPace(MovementPace.NORMAL).logisticsEligible(true).toolMatcher(EquipmentSelector::isAxe)
                .usesArea(true, false).usesChests(true, false).hasCompletionBehavior(true));
        registerBuiltIn(JobDescriptor.builder(AutomatonBuiltInJobs.FARMER, FarmerJob::new)
                .movementPace(MovementPace.NORMAL).logisticsEligible(true).toolMatcher(EquipmentSelector::isHoe)
                .usesArea(true, true).usesChests(true, false));
        registerBuiltIn(JobDescriptor.builder(AutomatonBuiltInJobs.GUARD, GuardJob::new)
                .movementPace(MovementPace.FAST).logisticsEligible(true).combat(true).decisionIntervalTicks(2)
                .toolMatcher(EquipmentSelector::isCombatWeapon).usesChests(true, false).usesCombatRadius(true));
        registerBuiltIn(JobDescriptor.builder(AutomatonBuiltInJobs.AGGRESSIVE_GUARD, AggressiveGuardJob::new)
                .movementPace(MovementPace.FAST).logisticsEligible(true).combat(true).decisionIntervalTicks(2)
                .toolMatcher(EquipmentSelector::isCombatWeapon).usesChests(true, false).usesCombatRadius(true));
        registerBuiltIn(JobDescriptor.builder(AutomatonBuiltInJobs.COURIER, CourierJob::new)
                .movementPace(MovementPace.NORMAL).logisticsEligible(false)
                .usesChests(true, true).hasCompletionBehavior(true));
        registerBuiltIn(JobDescriptor.builder(AutomatonBuiltInJobs.ROAM, RoamJob::new)
                .movementPace(MovementPace.NORMAL).logisticsEligible(true).combat(true).decisionIntervalTicks(2)
                .toolMatcher(EquipmentSelector::isCombatWeapon)
                .usesArea(true, true).usesChests(true, false).usesCombatRadius(true));
        registerBuiltIn(JobDescriptor.builder(AutomatonBuiltInJobs.TUNNEL, TunnelJob::new)
                .movementPace(MovementPace.NORMAL).logisticsEligible(true).toolMatcher(EquipmentSelector::isPickaxe)
                .usesArea(false, false).usesChests(true, false).hasCompletionBehavior(true));
        initialized = true;
    }

    private static void registerBuiltIn(JobDescriptor.Builder builder) {
        JOB_REGISTRY.register(builder.build());
    }
}
