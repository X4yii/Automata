package com.x4yi.automata.movement;

import java.util.List;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;

final class GoalSlotSpreader {

    private static final double MIN_SPREAD_RADIUS = 0.2D;
    private static final double[] RING_ANGLES = {
        0.0D,
        Math.PI * 0.25D,
        Math.PI * 0.5D,
        Math.PI * 0.75D,
        Math.PI,
        Math.PI * 1.25D,
        Math.PI * 1.5D,
        Math.PI * 1.75D
    };

    private GoalSlotSpreader() {}

    static BlockPos spreadSharedGoal(
            World world,
            BlockPos rawGoal,
            int botId,
            List<EntityLivingBase> nearbyAllies) {
        double radius = AutomataConfig.goalSlotSpreadRadius;
        if (world == null || rawGoal == null || radius <= MIN_SPREAD_RADIUS || nearbyAllies == null || nearbyAllies.isEmpty()) {
            return rawGoal;
        }
        boolean hasNearbyAutomaton = false;
        for (int i = 0, n = nearbyAllies.size(); i < n; i++) {
            EntityLivingBase ally = nearbyAllies.get(i);
            if (ally instanceof EntityAutomaton && ally.getEntityId() != botId && ally.isEntityAlive()) {
                hasNearbyAutomaton = true;
                break;
            }
        }
        if (!hasNearbyAutomaton) {
            return rawGoal;
        }
        int startIdx = Math.floorMod(botId, RING_ANGLES.length);
        for (int k = 0; k < RING_ANGLES.length; k++) {
            double angle = RING_ANGLES[(startIdx + k) % RING_ANGLES.length];
            int sx = rawGoal.getX() + MathHelper.floor(Math.round(Math.cos(angle) * radius));
            int sz = rawGoal.getZ() + MathHelper.floor(Math.round(Math.sin(angle) * radius));
            for (int dy = 0; dy <= 1; dy++) {
                int sy = rawGoal.getY() + (dy == 0 ? 0 : -1);
                BlockPos cand = new BlockPos(sx, sy, sz);
                BlockPos below = cand.down();
                if (world.isBlockLoaded(cand)
                        && CellClassifier.isSolidSupport(world, below)
                        && CellClassifier.isPassable(world, cand)
                        && CellClassifier.isPassable(world, cand.up())
                        && !CellClassifier.isHazard(world.getBlockState(below))
                        && !HazardBlockClassifier.isDamagingContactBlock(world, below, world.getBlockState(below))) {
                    return cand;
                }
            }
        }
        return rawGoal;
    }
}
