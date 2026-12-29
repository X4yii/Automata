package com.x4yi.automata.movement.construction;

import java.util.List;

import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathResult;

public final class BuildYieldService {

    private BuildYieldService() {}

    public static double claimRadiusSq() {
        double r = AutomataConfig.constructionClaimRadius;
        return r * r;
    }

    public static boolean tryAcquireBuildClaim(EntityAutomaton bot, BlockPos targetPos, long worldTime) {
        if (bot.getBrain() == null || bot.getBrain().getContext() == null) {
            return true;
        }
        SquadBlackboard board = bot.getBrain().getContext().getBlackboard();
        if (board == null) {
            return true;
        }
        return board.tryClaimBuildSpace(
                bot.getEntityId(),
                targetPos,
                claimRadiusSq(),
                worldTime,
                AutomataConfig.constructionClaimTtlTicks);
    }

    public static void releaseBuildClaim(EntityAutomaton bot) {
        if (bot.getBrain() == null || bot.getBrain().getContext() == null) {
            return;
        }
        SquadBlackboard board = bot.getBrain().getContext().getBlackboard();
        if (board != null) {
            board.releaseBuildSpace(bot.getEntityId());
        }
    }

    public static boolean isBuilderClaiming(EntityAutomaton bot, long worldTime) {
        if (bot.getBrain() == null || bot.getBrain().getContext() == null) {
            return false;
        }
        SquadBlackboard board = bot.getBrain().getContext().getBlackboard();
        return board != null && board.isBuilderClaiming(bot.getEntityId(), worldTime);
    }

    public static boolean isPositionClaimedByOther(EntityAutomaton bot, BlockPos pos, long worldTime) {
        if (bot.getBrain() == null || bot.getBrain().getContext() == null) {
            return false;
        }
        SquadBlackboard board = bot.getBrain().getContext().getBlackboard();
        return board != null && board.isPositionClaimedByOther(bot.getEntityId(), pos, claimRadiusSq(), worldTime);
    }

    public static boolean isTrailSharedWithSquad(
            WorldServer world,
            EntityAutomaton builder,
            long[] placedCells,
            int count) {
        if (count <= 0) {
            return false;
        }
        AxisAlignedBB scanBox = builder.getEntityBoundingBox().grow(8.0D, 4.0D, 8.0D);
        List<EntityAutomaton> nearby = world.getEntitiesWithinAABB(
                EntityAutomaton.class,
                scanBox,
                other -> other != null && other != builder && other.isEntityAlive() && !other.isDowned() && builder.isAlliedWith(other));
        if (nearby.isEmpty()) {
            return false;
        }
        for (int i = 0; i < nearby.size(); i++) {
            EntityAutomaton ally = nearby.get(i);
            PathResult allyPath = ally.getMovementController().getActivePath();
            if (allyPath != null && !allyPath.isEmpty()) {
                int len = Math.min(allyPath.length(), 16);
                for (int s = 0; s < len; s++) {
                    long step = allyPath.getStep(s);
                    int sx = PackedPos.unpackX(step);
                    int sy = PackedPos.unpackY(step);
                    int sz = PackedPos.unpackZ(step);
                    long supportKey = PackedPos.pack(sx, sy - 1, sz);
                    for (int c = 0; c < count; c++) {
                        if (placedCells[c] == supportKey || placedCells[c] == step) {
                            return true;
                        }
                    }
                }
            }
            for (int c = 0; c < count; c++) {
                long cell = placedCells[c];
                double cx = PackedPos.unpackX(cell) + 0.5D;
                double cy = PackedPos.unpackY(cell) + 1.0D;
                double cz = PackedPos.unpackZ(cell) + 0.5D;
                if (ally.getDistanceSq(cx, cy, cz) <= 9.0D) {
                    return true;
                }
            }
        }
        return false;
    }
}
