
package com.x4yi.automata.ai;

import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityTNTPrimed;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.entity.monster.IMob;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.jobs.CombatJobSupport;
import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.entity.EntityAutomaton;

public final class SurvivalEvaluator {

    public enum HazardResponse {
        LAVA_PILLAR_AND_ESCAPE,
        SEEK_WATER,
        SEEK_SHADE_COVER,
        FLEE_HAZARD
    }

    private static final double DANGER_SCAN_RADIUS = 8.0D;
    private static final int WATER_EXTINGUISH_SCAN_RADIUS = 14;
    private static final int COVER_SCAN_RADIUS = 10;
    private static final int LAVA_ESCAPE_SCAN_RADIUS = 10;
    private static final double REVIVE_RANGE_SQ = 6.25D;
    private static final double REVIVE_MAINTAIN_RANGE_SQ = 12.25D;
    private static final double REVIVE_SCAN_RADIUS = 24.0D;
    private static final long REVIVE_CHANNEL_TICKS = 40L;
    private static final double REVIVER_GUARD_SCAN_RADIUS = 16.0D;
    private static final double REVIVER_GUARD_RANGE_SQ = 12.25D;
    private SurvivalEvaluator() {}

    public static boolean isImmediateHazard(EntityAutomaton bot) {
        return com.x4yi.automata.movement.HazardBlockClassifier.isBotInDangerousFluidOrFire(bot)
                || bot.posY < 0.0D
                || com.x4yi.automata.movement.SwimController.isAirEmergency(bot);
    }

    public static boolean isImmediateHazard(AutomatonAIContext ctx) {
        return isImmediateHazard(ctx.getAutomaton())
                || ctx.hasCachedExplosiveHazard(DANGER_SCAN_RADIUS)
                || ExplosiveHazardDetector.findIntersectingAreaHazard(ctx, DANGER_SCAN_RADIUS + 2.0D) != null;
    }

    public static boolean hasActionableLowHealthSurvival(AutomatonAIContext ctx) {
        EntityAutomaton bot = ctx.getAutomaton();
        if (bot.getHealthRatio() >= com.x4yi.automata.ai.jobs.CombatTuning.SURVIVAL_LOW_HEALTH_RATIO
                && !bot.isPotionActive(net.minecraft.init.MobEffects.WITHER)) {
            return false;
        }
        if (EquipmentSelector.findHealingOrCureConsumableSlot(
                bot,
                bot.getHealthRatio() < com.x4yi.automata.ai.jobs.CombatTuning.CONSUMABLE_HEAL_RATIO,
                bot.isPotionActive(net.minecraft.init.MobEffects.WITHER)) >= 0) {
            return true;
        }
        return com.x4yi.automata.ai.jobs.ThreatFieldEvaluator.assessLocalThreats(ctx, bot).enemyCount() > 0
                || bot.getRevengeTarget() != null;
    }

    public static boolean handleLowHealthSurvival(AutomatonAIContext ctx) {
        EntityAutomaton bot = ctx.getAutomaton();
        if (bot.getHealthRatio() >= com.x4yi.automata.ai.jobs.CombatTuning.SURVIVAL_LOW_HEALTH_RATIO
                && !bot.isPotionActive(net.minecraft.init.MobEffects.WITHER)) {
            return false;
        }
        if (com.x4yi.automata.ai.jobs.TacticalUtilityController.tryDrinkConsumable(ctx)) {
            return true;
        }
        com.x4yi.automata.ai.jobs.ThreatFieldEvaluator.ThreatAssessment threats =
                com.x4yi.automata.ai.jobs.ThreatFieldEvaluator.assessLocalThreats(ctx, bot);
        if (threats.enemyCount() > 0) {
            OffhandPolicy.noteCombatThreat(bot, ctx.getWorldTime());
        }
        if (threats.enemyCount() > 0 && threats.hasEscapeVector()) {
            EntityLivingBase threatRef = bot.getRevengeTarget();
            if (com.x4yi.automata.ai.jobs.AerialCombatController.tryAerialLowHealthRetreat(
                    ctx, bot, threatRef, threats, ctx.getWorldTime())) {
                ctx.stopGroundNavigation();
                return true;
            }
            BlockPos escape = com.x4yi.automata.ai.jobs.ThreatFieldEvaluator.findEscapeAnchor(ctx, bot, threats, 11.0D);
            if (escape != null) {
                ctx.requestPathTo(escape, true);
                return true;
            }
            ctx.stopNavigation();
            ctx.getMovement().moveDirectlyToward(
                    bot.posX + threats.escapeX() * 4.0D,
                    bot.posZ + threats.escapeZ() * 4.0D,
                    1.20F,
                    true);
            return true;
        }
        EntityLivingBase revenge = bot.getRevengeTarget();
        if (revenge != null && revenge.isEntityAlive()) {
            OffhandPolicy.noteCombatThreat(bot, ctx.getWorldTime());
            if (com.x4yi.automata.ai.jobs.AerialCombatController.tryAerialLowHealthRetreat(
                    ctx, bot, revenge, threats, ctx.getWorldTime())) {
                ctx.stopGroundNavigation();
                return true;
            }
            fleeFrom(ctx, revenge.getPositionVector());
            return true;
        }
        return false;
    }

    public static boolean tickVoidRescue20Hz(AutomatonAIContext ctx) {
        EntityAutomaton bot = ctx.getAutomaton();
        if (bot.posY >= 0.0D) {
            if (bot.onGround && bot.posY >= 1.0D && !bot.isInLava() && !bot.isInWater()) {
                ctx.recordSafePos(bot.getPosition());
            }
            return false;
        }
        return rescueFromVoid(ctx, bot);
    }

    private static boolean rescueFromVoid(AutomatonAIContext ctx, EntityAutomaton bot) {
        WorldServer world = ctx.getWorld();
        BlockPos destination = null;
        if (bot.getOwnerUuid() != null && world.getMinecraftServer() != null) {
            net.minecraft.entity.player.EntityPlayerMP owner =
                    world.getMinecraftServer().getPlayerList().getPlayerByUUID(bot.getOwnerUuid());
            if (owner != null && owner.isEntityAlive()
                    && owner.world.provider.getDimension() == world.provider.getDimension()) {
                destination = findSafeSpotNear(world, owner.getPosition(), 3, 2);
                if (destination == null) {
                    destination = owner.getPosition();
                }
            }
        }
        if (destination == null) {
            destination = ctx.getLastSafePos();
        }
        if (destination != null) {
            bot.fallDistance = 0.0F;
            bot.motionX = 0.0D;
            bot.motionY = 0.0D;
            bot.motionZ = 0.0D;
            ctx.stopNavigation();
            bot.setPositionAndUpdate(destination.getX() + 0.5D, destination.getY(), destination.getZ() + 0.5D);
            bot.playSound(net.minecraft.init.SoundEvents.ENTITY_ENDERMEN_TELEPORT, 0.8F, 1.0F);
            return true;
        }
        return false;
    }

    @Nullable
    private static BlockPos findSafeSpotNear(WorldServer world, BlockPos center, int radiusXZ, int radiusY) {
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int dy = -radiusY; dy <= radiusY; dy++) {
            for (int dx = -radiusXZ; dx <= radiusXZ; dx++) {
                for (int dz = -radiusXZ; dz <= radiusXZ; dz++) {
                    BlockPos candidate = center.add(dx, dy, dz);
                    if (candidate.getY() < 1 || candidate.getY() > 254 || !world.isBlockLoaded(candidate)) {
                        continue;
                    }
                    if (!world.getBlockState(candidate.down()).getMaterial().blocksMovement()) {
                        continue;
                    }
                    if (world.getBlockState(candidate).getMaterial().blocksMovement()
                            || world.getBlockState(candidate.up()).getMaterial().blocksMovement()) {
                        continue;
                    }
                    Material feetMat = world.getBlockState(candidate).getMaterial();
                    if (feetMat == Material.LAVA || feetMat == Material.FIRE) {
                        continue;
                    }
                    double dSq = candidate.distanceSq(center);
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        best = candidate;
                    }
                }
            }
        }
        return best;
    }

    public static boolean handleSurvival(AutomatonAIContext ctx) {
        return handleImmediateSelfSurvival(ctx) || handleSquadRevive(ctx);
    }

    public static boolean handleImmediateSelfSurvival(AutomatonAIContext ctx) {
        EntityAutomaton bot = ctx.getAutomaton();
        if (bot.posY < 0.0D) {
            ctx.resetReviveChannel();
            return rescueFromVoid(ctx, bot);
        }
        if (com.x4yi.automata.movement.HazardBlockClassifier.isBotInDangerousFluidOrFire(bot)) {
            ctx.resetReviveChannel();
            escapeHazard(ctx, bot.getPosition());
            return true;
        }
        if (com.x4yi.automata.movement.SwimController.isAirEmergency(bot)) {
            ctx.resetReviveChannel();
            swimToAirSurface(ctx, bot);
            return true;
        }

        Entity explosive = findImminentExplosive(bot);
        if (explosive != null) {
            ctx.resetReviveChannel();
            if (bot.getFlightController().isEffectivelyAirborne(bot)
                    && com.x4yi.automata.ai.jobs.AerialCombatController.flyAwayFromThreat(
                            ctx, bot, explosive, ctx.getWorldTime())) {
                ctx.stopGroundNavigation();
                return true;
            }
            fleeFrom(ctx, explosive.getPositionVector());
            return true;
        }

        Entity areaHazard = ExplosiveHazardDetector.findIntersectingAreaHazard(ctx, DANGER_SCAN_RADIUS + 2.0D);
        if (areaHazard != null) {
            ctx.resetReviveChannel();
            evadeAreaHazard(ctx, bot, areaHazard);
            return true;
        }
        return false;
    }

    public static boolean handleSquadRevive(AutomatonAIContext ctx) {
        EntityAutomaton bot = ctx.getAutomaton();
        long now = ctx.getWorldTime();
        SquadBlackboard board = ctx.getBlackboard();
        boolean coop = ctx.getTaskConfig().isSquadCooperation();
        EntityAutomaton downedBot = findNearestRevivableAlly(ctx, bot, board, coop, now);
        if (downedBot != null) {
            double distSq = bot.getDistanceSq(downedBot);
            if (coop && !board.tryClaimReviveDuty(bot.getEntityId(), downedBot.getEntityId(), bot.getPosition(), distSq, now)) {
                ctx.resetReviveChannel();
                return false;
            }
            boolean alreadyChanneling = ctx.getRevivingTargetId() == downedBot.getEntityId();
            double activeRangeSq = alreadyChanneling ? REVIVE_MAINTAIN_RANGE_SQ : REVIVE_RANGE_SQ;
            if (distSq <= activeRangeSq) {
                if (bot.getHealthRatio() < 0.25F) {
                    EntityLivingBase perimeterThreat = findImmediatePerimeterThreat(ctx, bot, downedBot);
                    if (perimeterThreat != null) {
                        board.clearReviveInProgress(bot.getEntityId());
                        ctx.resetReviveChannel();
                        CombatJobSupport.engageTarget(ctx, perimeterThreat, true);
                        return true;
                    }
                }
                ctx.stopNavigation();
                ctx.getMovement().lookSmoothlyAt(downedBot.posX, downedBot.posY + 0.35D, downedBot.posZ);
                bot.swingArm(EnumHand.MAIN_HAND);
                board.reportReviveInProgress(bot.getEntityId(), downedBot.getEntityId(), bot.getPosition(), distSq, now);
                if (ctx.advanceReviveChannel(downedBot.getEntityId()) >= REVIVE_CHANNEL_TICKS) {
                    downedBot.revive(0.4F);
                    downedBot.world.setEntityState(downedBot, (byte) 7);
                    board.clearDowned(downedBot.getEntityId());
                    board.clearReviveInProgress(bot.getEntityId());
                    ctx.resetReviveChannel();
                }
            } else {
                ctx.resetReviveChannel();
                if (ctx.isGoalOnCooldown(downedBot.getPosition(), now)) {
                    board.clearReviveInProgress(bot.getEntityId());
                    return false;
                }
                ctx.requestPathTo(downedBot.getPosition(), true);
            }
            return true;
        }
        board.clearReviveInProgress(bot.getEntityId());

        if (coop) {
            SquadBlackboard.ReviveAlert activeRevive = board.findActiveReviverForSquad(bot.getEntityId(), now);
            if (activeRevive != null) {
                Entity reviverEntity = ctx.getWorld().getEntityByID(activeRevive.reviverEntityId());
                if (reviverEntity instanceof EntityAutomaton reviver && reviver.isEntityAlive() && !reviver.isDowned()) {
                    defendReviverAtAllCosts(ctx, bot, reviver);
                    ctx.resetReviveChannel();
                    return true;
                }
                board.clearReviveInProgress(activeRevive.reviverEntityId());
            }
        }

        ctx.resetReviveChannel();
        return false;
    }

    private static EntityAutomaton findNearestRevivableAlly(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            SquadBlackboard board,
            boolean coop,
            long now) {
        if (coop) {
            Map.Entry<Integer, BlockPos> downed = board.findNearestDowned(bot.getEntityId(), bot.getPosition(), now);
            if (downed != null) {
                Entity ally = ctx.getWorld().getEntityByID(downed.getKey());
                if (ally instanceof EntityAutomaton downedBot && downedBot.isDowned()) {
                    return downedBot;
                }
                board.clearDowned(downed.getKey());
            }
        }
        List<net.minecraft.entity.EntityLivingBase> nearby = ctx.getNearbyLivingEntities(REVIVE_SCAN_RADIUS);
        EntityAutomaton best = null;
        double bestDistSq = Double.MAX_VALUE;
        double maxDistSq = REVIVE_SCAN_RADIUS * REVIVE_SCAN_RADIUS;
        for (net.minecraft.entity.EntityLivingBase entity : nearby) {
            if (!(entity instanceof EntityAutomaton candidate)
                    || candidate == bot
                    || !candidate.isEntityAlive()
                    || !candidate.isDowned()) {
                continue;
            }
            if (!bot.isAlliedWith(candidate)) {
                continue;
            }
            if (coop && board.isDownedBeingRevivedByOther(bot.getEntityId(), candidate.getEntityId(), now)) {
                continue;
            }
            double dSq = bot.getDistanceSq(candidate);
            if (dSq <= maxDistSq && dSq < bestDistSq) {
                bestDistSq = dSq;
                best = candidate;
            }
        }
        return best;
    }

    private static void defendReviverAtAllCosts(AutomatonAIContext ctx, EntityAutomaton defender, EntityAutomaton reviver) {
        AxisAlignedBB box = reviver.getEntityBoundingBox().grow(REVIVER_GUARD_SCAN_RADIUS);
        List<EntityLivingBase> candidates = defender.world.getEntitiesWithinAABB(
                EntityLivingBase.class,
                box,
                e -> e != null && e != defender && e != reviver && CombatJobSupport.isValidCombatCandidate(ctx, e));
        EntityLivingBase nearestThreat = null;
        double bestDistSq = Double.MAX_VALUE;
        for (EntityLivingBase candidate : candidates) {
            double distSq = reviver.getDistanceSq(candidate);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                nearestThreat = candidate;
            }
        }
        if (nearestThreat != null) {
            CombatJobSupport.engageTarget(ctx, nearestThreat, true);
        } else {
            EntityLivingBase areaThreat = CombatJobSupport.findNearestTarget(
                    ctx, defender.getPosition(), 24.0D, candidate -> candidate != reviver);
            if (areaThreat != null) {
                CombatJobSupport.engageTarget(ctx, areaThreat, true);
            } else if (defender.getDistanceSq(reviver) > REVIVER_GUARD_RANGE_SQ) {
                ctx.requestPathTo(reviver.getPosition(), true);
            } else {
                ctx.stopNavigation();
            }
        }
    }

    private static boolean isUsingRangedWeapon(EntityAutomaton bot) {
        return com.x4yi.automata.ai.jobs.RangedCombatController.hasReadyRangedWeapon(bot);
    }

    private static Entity findImminentExplosive(EntityAutomaton bot) {
        return ExplosiveHazardDetector.findNearestExplosive(bot, DANGER_SCAN_RADIUS);
    }

    public static void tickLavaEscape20Hz(AutomatonAIContext ctx) {
        EntityAutomaton bot = ctx.getAutomaton();
        WorldServer world = ctx.getWorld();
        BlockPos feet = bot.getPosition();
        boolean inDangerousFluid = bot.isInLava()
                || (world.isBlockLoaded(feet)
                        && com.x4yi.automata.movement.HazardBlockClassifier.isDangerousFluid(world.getBlockState(feet)));
        if (!inDangerousFluid) {
            return;
        }
        if (bot.isEating()) {
            bot.cancelEating();
        }
        BlockPos below = feet.down();
        if (world.isBlockLoaded(below) && !world.getBlockState(below).getMaterial().isSolid()) {
            ctx.getMovement().placeSupportBlockAt(world, below, false, true);
        }
        if (world.isBlockLoaded(feet)
                && (world.getBlockState(feet).getMaterial() == Material.LAVA
                        || com.x4yi.automata.movement.HazardBlockClassifier.isDangerousFluid(world.getBlockState(feet)))) {
            ctx.getMovement().placeSupportBlockAt(world, feet, false, true);
        }
        if (bot.motionY < 0.25D) {
            bot.motionY = 0.25D;
        }
        bot.getJumpHelper().setJumping();
    }

    private static void swimToAirSurface(AutomatonAIContext ctx, EntityAutomaton bot) {
        bot.setSurfacingForAir(true);
        com.x4yi.automata.movement.AquaticMotionPolicy.WaterColumnInfo col = bot.getCachedWaterColumn();
        if (!col.hasCeilingAbove()) {
            com.x4yi.automata.movement.SwimController.applyCalmSurfaceBreathing(bot, col);
            if (!bot.isInsideOfMaterial(Material.WATER)) {
                ctx.pauseNavigationForDirectControl();
                ctx.getMovement().applyDirectStrafe(0.0F, 0.0F, 1.0F);
                return;
            }
            if (col.surfaceY() - bot.posY <= 6.0D) {
                ctx.pauseNavigationForDirectControl();
                ctx.getMovement().lookSmoothlyAt(bot.posX, col.surfaceY() + 1.0D, bot.posZ);
                ctx.getMovement().applyDirectStrafe(0.0F, 0.0F, 1.0F);
                return;
            }
        }
        BlockPos bestAir = com.x4yi.automata.movement.SwimController.findNearestAirOrBubbleSpot(bot, 12, 6);
        if (bestAir != null) {
            ctx.requestPathTo(bestAir, true);
        } else {
            BlockPos origin = bot.getPosition();
            if (col.hasCeilingAbove()) {
                if (bot.getTaskConfig().isAllowBreakThrough()
                        && com.x4yi.automata.config.AutomataConfig.allowTerrainModificationInPathing) {
                    BlockPos ceilingPos = new BlockPos(origin.getX(), (int) Math.floor(col.surfaceY()), origin.getZ());
                    if (ctx.getWorld().isBlockLoaded(ceilingPos)
                            && ctx.getWorld().getBlockState(ceilingPos).getBlockHardness(ctx.getWorld(), ceilingPos) >= 0.0F
                            && com.x4yi.automata.compat.ClaimProtectionCompat.canModifyBlock(ctx.getWorld(), bot, ceilingPos)) {
                        ctx.pauseNavigationForDirectControl();
                        ctx.getMiningController().stepBreakBlock(ctx.getWorld(), bot, ceilingPos);
                        return;
                    }
                }
                double escY = com.x4yi.automata.movement.AquaticMotionPolicy.computeSubmergedCruiseY(
                        bot.posY, col.floorY(), col.surfaceY(), col.depth(), false);
                ctx.pauseNavigationForDirectControl();
                bot.setSprinting(bot.getHunger() > 6.0F);
                double lookYawRad = Math.toRadians(bot.rotationYaw + (bot.collidedHorizontally ? 90.0F : 0.0F));
                double dirX = -Math.sin(lookYawRad);
                double dirZ = Math.cos(lookYawRad);
                ctx.getMovement().lookSmoothlyAt(
                        bot.posX + dirX * 6.0D, escY + 0.25D, bot.posZ + dirZ * 6.0D);
                ctx.getMovement().applyDirectStrafe(0.95F, 0.0F, 1.15F);
            } else {
                ctx.requestPathTo(new BlockPos(origin.getX(), Math.min(254, origin.getY() + 6), origin.getZ()), true);
            }
        }
    }

    static HazardResponse classifyHazardResponse(boolean inLava, boolean hasWaterNearby, boolean hasShadeNearby) {
        if (inLava) {
            return HazardResponse.LAVA_PILLAR_AND_ESCAPE;
        }
        if (hasWaterNearby) {
            return HazardResponse.SEEK_WATER;
        }
        if (hasShadeNearby) {
            return HazardResponse.SEEK_SHADE_COVER;
        }
        return HazardResponse.FLEE_HAZARD;
    }

    private static void evadeAreaHazard(AutomatonAIContext ctx, EntityAutomaton bot, Entity hazard) {
        if (bot.getFlightController().isEffectivelyAirborne(bot)
                && com.x4yi.automata.ai.jobs.AerialCombatController.flyAwayFromThreat(
                        ctx, bot, hazard, ctx.getWorldTime())) {
            ctx.stopGroundNavigation();
            return;
        }
        double dx = bot.posX - hazard.posX;
        double dz = bot.posZ - hazard.posZ;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.05D) {
            double yawRad = Math.toRadians(bot.rotationYaw);
            dx = -Math.sin(yawRad);
            dz = Math.cos(yawRad);
            len = 1.0D;
        }
        double nx = dx / len;
        double nz = dz / len;
        double escapeDist = ExplosiveHazardDetector.computeEffectiveStaticHazardRadius(hazard)
                + bot.width * 0.5D
                + 2.5D;
        BlockPos goal = new BlockPos(
                Math.floor(hazard.posX + nx * escapeDist),
                Math.floor(bot.posY),
                Math.floor(hazard.posZ + nz * escapeDist));
        BlockPos safe = findNearestSafeDrySpot(ctx.getWorld(), goal, 3, 2, false);
        ctx.requestPathTo(safe != null ? safe : goal, true);
        if (!bot.isInWater()) {
            ctx.getMovement().lookSmoothlyAt(
                    bot.posX + nx * 3.0D,
                    bot.posY + bot.getEyeHeight(),
                    bot.posZ + nz * 3.0D);
            ctx.getMovement().moveDirectlyToward(bot.posX + nx * 2.5D, bot.posZ + nz * 2.5D, 1.15F, false);
        }
    }

    private static void escapeHazard(AutomatonAIContext ctx, BlockPos pos) {
        EntityAutomaton bot = ctx.getAutomaton();
        WorldServer world = ctx.getWorld();
        boolean inDangerousFluid = bot.isInLava()
                || (world.isBlockLoaded(pos)
                        && com.x4yi.automata.movement.HazardBlockClassifier.isDangerousFluid(world.getBlockState(pos)));
        if (inDangerousFluid) {
            BlockPos drySpot = findNearestSafeDrySpotExcludingOrigin(world, pos, LAVA_ESCAPE_SCAN_RADIUS, 3, false);
            if (drySpot != null) {
                ctx.requestPathTo(drySpot, true);
                return;
            }
            if (bot.isInLava() || inDangerousFluid) {
                bot.getJumpHelper().setJumping();
            }
            return;
        }
        if (com.x4yi.automata.ai.jobs.TacticalUtilityController.trySelfExtinguishWithWaterBucket(ctx)) {
            return;
        }
        BlockPos safeSpot = findNearestSafeDrySpotExcludingOrigin(world, pos, 6, 2, false);
        if (safeSpot != null) {
            ctx.requestPathTo(safeSpot, true);
            return;
        }
        BlockPos waterSpot = findNearestWaterSpot(world, pos, WATER_EXTINGUISH_SCAN_RADIUS, 3);
        if (waterSpot != null) {
            ctx.requestPathTo(waterSpot, true);
        }
    }

    @Nullable
    private static BlockPos findNearestSafeDrySpotExcludingOrigin(
            WorldServer world,
            BlockPos origin,
            int radiusXZ,
            int radiusY,
            boolean requireShade) {
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int dy = -radiusY; dy <= radiusY; dy++) {
            for (int dx = -radiusXZ; dx <= radiusXZ; dx++) {
                for (int dz = -radiusXZ; dz <= radiusXZ; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    BlockPos candidate = origin.add(dx, dy, dz);
                    if (!isSafeDrySpot(world, candidate)) {
                        continue;
                    }
                    if (requireShade && world.canSeeSky(candidate)) {
                        continue;
                    }
                    double dSq = candidate.distanceSq(origin);
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        best = candidate;
                    }
                }
            }
        }
        return best;
    }

    @Nullable
    private static BlockPos findNearestWaterSpot(WorldServer world, BlockPos origin, int radiusXZ, int radiusY) {
        int ox = origin.getX();
        int oy = origin.getY();
        int oz = origin.getZ();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos head = new BlockPos.MutableBlockPos();
        int bestX = 0;
        int bestY = -1;
        int bestZ = 0;
        double bestDistSq = Double.MAX_VALUE;
        for (int dy = -radiusY; dy <= radiusY; dy++) {
            int cy = oy + dy;
            if (cy < 1 || cy > 253) {
                continue;
            }
            for (int dx = -radiusXZ; dx <= radiusXZ; dx++) {
                int cx = ox + dx;
                for (int dz = -radiusXZ; dz <= radiusXZ; dz++) {
                    int cz = oz + dz;
                    double dSq = (double) dx * dx + (double) dy * dy + (double) dz * dz;
                    if (dSq >= bestDistSq) {
                        continue;
                    }
                    cursor.setPos(cx, cy, cz);
                    if (!world.isBlockLoaded(cursor)
                            || world.getBlockState(cursor).getMaterial() != Material.WATER) {
                        continue;
                    }
                    head.setPos(cx, cy + 1, cz);
                    if (!isPassableNonHazard(world, head)) {
                        continue;
                    }
                    bestDistSq = dSq;
                    bestX = cx;
                    bestY = cy;
                    bestZ = cz;
                }
            }
        }
        return bestY >= 0 ? new BlockPos(bestX, bestY, bestZ) : null;
    }

    @Nullable
    private static BlockPos findNearestSafeDrySpot(
            WorldServer world,
            BlockPos origin,
            int radiusXZ,
            int radiusY,
            boolean requireShade) {
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int dy = -radiusY; dy <= radiusY; dy++) {
            for (int dx = -radiusXZ; dx <= radiusXZ; dx++) {
                for (int dz = -radiusXZ; dz <= radiusXZ; dz++) {
                    BlockPos candidate = origin.add(dx, dy, dz);
                    if (!isSafeDrySpot(world, candidate)) {
                        continue;
                    }
                    if (requireShade && world.canSeeSky(candidate)) {
                        continue;
                    }
                    double dSq = candidate.distanceSq(origin);
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        best = candidate;
                    }
                }
            }
        }
        return best;
    }

    private static boolean isSafeDrySpot(WorldServer world, BlockPos feet) {
        if (!world.isBlockLoaded(feet)) {
            return false;
        }
        BlockPos below = feet.down();
        if (!world.isBlockLoaded(below)) {
            return false;
        }
        net.minecraft.block.state.IBlockState belowState = world.getBlockState(below);
        if (!belowState.getMaterial().isSolid()
                || com.x4yi.automata.movement.HazardBlockClassifier.isDamagingContactBlock(world, below, belowState)) {
            return false;
        }
        if (!isPassableDryNonHazard(world, feet) || !isPassableDryNonHazard(world, feet.up())) {
            return false;
        }
        for (EnumFacing facing : EnumFacing.HORIZONTALS) {
            BlockPos adjPos = feet.offset(facing);
            if (!world.isBlockLoaded(adjPos)) {
                continue;
            }
            net.minecraft.block.state.IBlockState adjState = world.getBlockState(adjPos);
            if (com.x4yi.automata.movement.HazardBlockClassifier.isDamagingContactBlock(world, adjPos, adjState)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isPassableNonHazard(WorldServer world, BlockPos pos) {
        if (!world.isBlockLoaded(pos)) {
            return false;
        }
        net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
        if (com.x4yi.automata.movement.HazardBlockClassifier.isDamagingContactBlock(world, pos, state)) {
            return false;
        }
        return world.isAirBlock(pos) || state.getCollisionBoundingBox(world, pos) == null;
    }

    private static boolean isPassableDryNonHazard(WorldServer world, BlockPos pos) {
        if (!world.isBlockLoaded(pos)) {
            return false;
        }
        net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
        if (state.getMaterial().isLiquid()
                || com.x4yi.automata.movement.HazardBlockClassifier.isDamagingContactBlock(world, pos, state)) {
            return false;
        }
        return world.isAirBlock(pos) || state.getCollisionBoundingBox(world, pos) == null;
    }

    private static void fleeFrom(AutomatonAIContext ctx, Vec3d threatPos) {
        EntityAutomaton bot = ctx.getAutomaton();
        Vec3d away = bot.getPositionVector().subtract(threatPos);
        if (away.lengthSquared() < 0.01D) {
            away = new Vec3d(1.0D, 0.0D, 0.0D);
        }
        Vec3d norm = away.normalize().scale(10.0D);
        BlockPos safeTarget = new BlockPos(bot.posX + norm.x, bot.posY, bot.posZ + norm.z);
        ctx.requestPathTo(safeTarget, true);
    }

    @Nullable
    private static EntityLivingBase findImmediatePerimeterThreat(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityAutomaton downedBot) {
        double scanRadius = isUsingRangedWeapon(bot) ? 16.0D : 4.5D;
        double scanRadiusSq = scanRadius * scanRadius;
        List<EntityLivingBase> nearby = ctx.getNearbyLivingEntities(Math.max(16.0D, scanRadius + 4.0D));
        EntityLivingBase nearest = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int i = 0, n = nearby.size(); i < n; i++) {
            EntityLivingBase candidate = nearby.get(i);
            if (candidate == bot || candidate == downedBot || !candidate.isEntityAlive()) {
                continue;
            }
            if (Math.abs(candidate.posY - downedBot.posY) > 4.0D || downedBot.getDistanceSq(candidate) > scanRadiusSq) {
                continue;
            }
            if (!com.x4yi.automata.ai.jobs.EntityRelationClassifier.isHostileCandidate(candidate, bot)
                    || !CombatJobSupport.isValidCombatCandidate(ctx, candidate)) {
                continue;
            }
            double dSq = bot.getDistanceSq(candidate);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                nearest = candidate;
            }
        }
        return nearest;
    }
}

