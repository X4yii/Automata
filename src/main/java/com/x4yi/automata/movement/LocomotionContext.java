package com.x4yi.automata.movement;

import java.util.List;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import com.x4yi.automata.ai.WorldEntitySpatialIndex;
import com.x4yi.automata.entity.EntityAutomaton;

public final class LocomotionContext {

    private static final double PASSABLE_SURFACE_EPS = 0.1875D;
    private static final double LANDING_OCCUPANCY_XZ = 0.85D;
    private static final double LANDING_OCCUPANCY_Y_DOWN = 0.25D;
    private static final double LANDING_OCCUPANCY_Y_UP = 1.85D;

    private final BlockPos.MutableBlockPos scratchA = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos scratchB = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos scratchC = new BlockPos.MutableBlockPos();
    private final double[] lookaheadScratch = new double[2];

    private long cachedLedgeTick = Long.MIN_VALUE;
    private boolean cachedBotExposedLedge;

    public double[] getLookaheadScratch() {
        return lookaheadScratch;
    }

    public void invalidateCache() {
        cachedLedgeTick = Long.MIN_VALUE;
    }

    public boolean isBotOnExposedLedge(EntityAutomaton bot, long nowTick) {
        if (cachedLedgeTick != nowTick) {
            cachedLedgeTick = nowTick;
            scratchA.setPos(
                    MathHelper.floor(bot.posX),
                    MathHelper.floor(bot.posY + 0.1D),
                    MathHelper.floor(bot.posZ));
            cachedBotExposedLedge = GroundEdgeGuard.isExposedLedge(bot.world, scratchA);
        }
        return cachedBotExposedLedge;
    }

    public boolean isCellExposedLedge(World world, int x, int y, int z) {
        scratchA.setPos(x, y, z);
        return GroundEdgeGuard.isExposedLedge(world, scratchA);
    }

    public boolean isSupportSolid(World world, int x, int y, int z) {
        scratchA.setPos(x, y, z);
        return CellClassifier.isSolidSupport(world, scratchA);
    }

    public double resolveSurfaceY(World world, int stepX, int stepY, int stepZ) {
        if (stepY <= 0) {
            return stepY;
        }
        scratchA.setPos(stepX, stepY - 1, stepZ);
        if (!world.isBlockLoaded(scratchA)) {
            return stepY;
        }
        AxisAlignedBB box = world.getBlockState(scratchA).getCollisionBoundingBox(world, scratchA);
        if (box == null || box.maxY <= PASSABLE_SURFACE_EPS || box.maxY >= 1.0D) {
            return stepY;
        }
        return (stepY - 1) + box.maxY;
    }

    public boolean isStandingOnFarmland(EntityAutomaton bot) {
        scratchA.setPos(
                MathHelper.floor(bot.posX),
                MathHelper.floor(bot.posY - 0.1D),
                MathHelper.floor(bot.posZ));
        return bot.world.isBlockLoaded(scratchA)
                && com.x4yi.automata.compat.ModdedCapabilityHelper.isCultivatedFarmland(
                        bot.world, scratchA, bot.world.getBlockState(scratchA));
    }

    public boolean isCorridorClearForPurePursuit(World world, int botX, int botZ, int stepY, int targetX, int targetZ) {
        int minX = Math.min(botX, targetX);
        int maxX = Math.max(botX, targetX);
        int minZ = Math.min(botZ, targetZ);
        int maxZ = Math.max(botZ, targetZ);
        if (maxX - minX > 3 || maxZ - minZ > 3) {
            return false;
        }
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                scratchA.setPos(x, stepY - 1, z);
                if (!CellClassifier.isSolidSupport(world, scratchA)) {
                    return false;
                }
                scratchA.setPos(x, stepY, z);
                scratchB.setPos(x, stepY + 1, z);
                if (!CellClassifier.isPassable(world, scratchA) || !CellClassifier.isPassable(world, scratchB)) {
                    return false;
                }
            }
        }
        return true;
    }

    public boolean isLandingOccupiedByOtherBot(World world, EntityAutomaton self, int lx, int ly, int lz) {
        double cx = lx + 0.5D;
        double cz = lz + 0.5D;
        List<EntityLivingBase> friendlies = WorldEntitySpatialIndex.getFriendlies(world);
        for (int i = 0, n = friendlies.size(); i < n; i++) {
            EntityLivingBase entity = friendlies.get(i);
            if (!(entity instanceof EntityAutomaton other) || other == self || !other.isEntityAlive() || other.isDowned()) {
                continue;
            }
            if (Math.abs(other.posX - cx) <= LANDING_OCCUPANCY_XZ
                    && Math.abs(other.posZ - cz) <= LANDING_OCCUPANCY_XZ
                    && other.posY >= ly - LANDING_OCCUPANCY_Y_DOWN
                    && other.posY <= ly + LANDING_OCCUPANCY_Y_UP) {
                return true;
            }
        }
        return false;
    }

    public boolean canJumpObstacleAhead(EntityAutomaton bot, double dx, double dz) {
        int feetY = MathHelper.floor(bot.posY + 0.1D);
        scratchA.setPos(MathHelper.floor(bot.posX), feetY + 2, MathHelper.floor(bot.posZ));
        if (bot.world.isBlockLoaded(scratchA)
                && bot.world.getBlockState(scratchA).getCollisionBoundingBox(bot.world, scratchA) != null) {
            return false;
        }
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.001D) {
            return false;
        }
        int aheadX = MathHelper.floor(bot.posX + (dx / len) * 0.85D);
        int aheadZ = MathHelper.floor(bot.posZ + (dz / len) * 0.85D);
        scratchA.setPos(aheadX, feetY + 1, aheadZ);
        scratchB.setPos(aheadX, feetY + 2, aheadZ);
        if (!CellClassifier.isPassable(bot.world, scratchA) || !CellClassifier.isPassable(bot.world, scratchB)) {
            return false;
        }
        scratchC.setPos(aheadX, feetY, aheadZ);
        double topY = feetY + 1.0D;
        if (bot.world.isBlockLoaded(scratchC)) {
            AxisAlignedBB box = bot.world.getBlockState(scratchC).getCollisionBoundingBox(bot.world, scratchC);
            topY = box == null ? feetY : feetY + box.maxY;
        }
        return (topY - bot.posY) <= 1.15D;
    }

    public float chooseFreeStrafeDirection(EntityAutomaton bot) {
        float yawRad = bot.rotationYaw * 0.017453292F;
        double leftX = MathHelper.cos(yawRad);
        double leftZ = MathHelper.sin(yawRad);
        double lx = bot.posX + leftX * 0.85D;
        double lz = bot.posZ + leftZ * 0.85D;
        double rx = bot.posX - leftX * 0.85D;
        double rz = bot.posZ - leftZ * 0.85D;
        int feetY = MathHelper.floor(bot.posY + 0.1D);

        scratchA.setPos(MathHelper.floor(lx), feetY, MathHelper.floor(lz));
        scratchB.setPos(scratchA.getX(), feetY + 1, scratchA.getZ());
        boolean leftClear = GroundEdgeGuard.isPointGroundSafe(bot.world, lx, bot.posY, lz)
                && PathController.isPassableOrOpenable(bot.world, scratchA)
                && PathController.isPassableOrOpenable(bot.world, scratchB);

        scratchA.setPos(MathHelper.floor(rx), feetY, MathHelper.floor(rz));
        scratchB.setPos(scratchA.getX(), feetY + 1, scratchA.getZ());
        boolean rightClear = GroundEdgeGuard.isPointGroundSafe(bot.world, rx, bot.posY, rz)
                && PathController.isPassableOrOpenable(bot.world, scratchA)
                && PathController.isPassableOrOpenable(bot.world, scratchB);

        if (leftClear && !rightClear) {
            return 0.70F;
        }
        if (rightClear && !leftClear) {
            return -0.70F;
        }
        if (!leftClear) {
            return 0.0F;
        }
        return ((bot.ticksExisted / 12 + bot.getEntityId()) & 1) == 0 ? 0.65F : -0.65F;
    }

    public BlockPos.MutableBlockPos scratchBlockPos(int x, int y, int z) {
        return scratchC.setPos(x, y, z);
    }
}
