package com.x4yi.automata.ai.jobs;

import javax.annotation.Nullable;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemShield;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.items.IItemHandlerModifiable;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.world.FakePlayerService;

final class MeleeCombatController {

    private static final double ATTACK_RANGE_SQ = 9.0D;
    private static final double AXE_SPACE_MIN_SQ = 6.25D;
    private static final long ALLY_CHECK_INTERVAL_TICKS = 5L;

    private MeleeCombatController() {}

    static void engageWithAxeCrit(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state,
            double distSq,
            long now,
            boolean targetInvulnerable,
            boolean coop) {
        if (bot.isAttackReady() && bot.isHandActive()) {
            bot.resetActiveHand();
        }
        ctx.getMovement().pausePathForCombatStrafe();
        ctx.getMovement().lookSmoothlyAt(target.posX, target.posY + target.getEyeHeight(), target.posZ);

        double hitboxDistSq = CombatJobSupport.computeDistanceSqToHitbox(bot, target);
        WeaponCombatProfile profile = WeaponCombatProfile.resolve(bot.getHeldItemMainhand());
        double effectiveRangeSq = Math.max(ATTACK_RANGE_SQ, profile.getAttackRangeSq());
        if (hitboxDistSq <= effectiveRangeSq
                && bot.isAttackReady()
                && !targetInvulnerable
                && bot.canEntityBeSeen(target)) {
            boolean fallingCrit = !bot.onGround && bot.fallDistance > 0.0F && bot.motionY < -0.05D;
            boolean hasCritHeadroom = bot.onGround
                    && com.x4yi.automata.movement.CellClassifier.isPassable(ctx.getWorld(), bot.getPosition().up(2));
            boolean jumpTimedOut = state.axeCritJumpStartTick >= 0L && (now - state.axeCritJumpStartTick) >= 10L;
            if (bot.onGround && hasCritHeadroom && !jumpTimedOut && profile.prefersCrits()) {
                if (state.axeCritJumpStartTick < 0L || (now - state.axeCritJumpStartTick) > 18L) {
                    state.axeCritJumpStartTick = now;
                }
                bot.setSprinting(false);
                bot.getJumpHelper().setJumping();
                applyCombatStrafe(ctx, bot, target, state, 0.45F, state.strafeDir * 0.35F, false, now);
                return;
            }
            if (fallingCrit || bot.onGround || bot.isInWater() || bot.isFlightActive() || jumpTimedOut) {
                if (fallingCrit) {
                    bot.setSprinting(false);
                }
                state.axeCritJumpStartTick = -1L;
                performMeleeStrike(ctx, bot, target, state, now, coop);
                return;
            }
            applyCombatStrafe(ctx, bot, target, state, 0.55F, state.strafeDir * 0.45F, false, now);
            return;
        }

        if (!bot.isAttackReady() && hitboxDistSq < AXE_SPACE_MIN_SQ) {
            float[] input = CombatJobSupport.computeCombatStrafeInput(hitboxDistSq, false, false, true, state.strafeDir);
            applyCombatStrafe(ctx, bot, target, state, input[0], input[1], true, now);
            return;
        }

        if (bot.isAttackReady()) {
            if (hitboxDistSq > effectiveRangeSq) {
                applyCombatStrafe(ctx, bot, target, state, 1.0F, state.strafeDir * 0.40F, true, now);
            } else {
                bot.setSprinting(false);
                float[] input = CombatJobSupport.computeCombatStrafeInput(hitboxDistSq, false, false, false, state.strafeDir);
                applyCombatStrafe(ctx, bot, target, state, input[0], input[1], false, now);
            }
            if (bot.isInWater() && target.posY > bot.posY + 0.6D) {
                bot.getJumpHelper().setJumping();
            }
        } else {
            float[] input = CombatJobSupport.computeCombatStrafeInput(hitboxDistSq, false, false, false, state.strafeDir);
            applyCombatStrafe(ctx, bot, target, state, input[0], input[1], true, now);
        }
    }

    static void performMeleeStrike(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state,
            long now,
            boolean coop) {
        performMeleeStrike(ctx, bot, target, state, now, coop, true);
    }

    static void performMeleeStrike(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state,
            long now,
            boolean coop,
            boolean applySTap) {
        boolean wasInvulnerable = target.hurtResistantTime > target.maxHurtResistantTime / 2;
        float hpBefore = target.getHealth();
        bot.swingArm(EnumHand.MAIN_HAND);
        net.minecraft.entity.Entity strikeTarget = EntityHitboxHelper.resolveNearestAttackTarget(bot, target);
        FakePlayerService.attackEntity(ctx.getWorld(), bot, strikeTarget);
        float dealt = hpBefore - target.getHealth();
        double expectedMin = Math.max(1.0D, ctx.getLoadoutProfile().bestMeleeDamage() * 0.20D);
        if (!wasInvulnerable && state.trackedHitTargetId == target.getEntityId()) {
            if (dealt >= 0.0F && dealt < expectedMin) {
                if (++state.lowDamageStreak >= 2) {
                    if (dealt <= 0.5F && EntityHitboxHelper.isBotInFrontOfTarget(bot, target)) {
                        state.flankBehindUntilTick = now + 80L;
                    } else {
                        state.preferSecondaryWeaponUntilTick = now + 120L;
                    }
                    state.lowDamageStreak = 0;
                }
            } else {
                state.lowDamageStreak = 0;
            }
        }
        bot.setSprinting(false);
        state.sTapUntilTick = applySTap ? now + 3L : -1L;
        if (coop) {
            com.x4yi.automata.coordination.CombatDomain domain = bot.getFlightController().isEffectivelyAirborne(bot)
                    ? com.x4yi.automata.coordination.CombatDomain.AERIAL
                    : (bot.isInActiveAquaticCombat()
                            ? com.x4yi.automata.coordination.CombatDomain.AQUATIC
                            : com.x4yi.automata.coordination.CombatDomain.GROUND);
            ctx.getBlackboard().releaseAttackTurn(bot.getEntityId(), target.getEntityId(), domain, now);
        }
    }

    static void applyCombatStrafe(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state,
            float forward,
            float strafe,
            boolean allowSprintBunnyhop,
            long now) {
        if (now < state.flankBehindUntilTick && EntityHitboxHelper.isBotInFrontOfTarget(bot, target)) {
            int rearDir = EntityHitboxHelper.computeRearFlankStrafeDirection(bot, target);
            state.strafeDir = rearDir;
            strafe = rearDir * 0.95F;
            forward = Math.max(forward, 0.35F);
        } else if (ctx.getTaskConfig().isSquadCooperation() && now - state.lastStrafeFlipTick >= 6L) {
            double assignedAngle = ctx.getBlackboard().getAssignedFlankAngleRad(
                    bot.getEntityId(), target.getEntityId(), com.x4yi.automata.coordination.CombatDomain.GROUND, now);
            if (!Double.isNaN(assignedAngle)) {
                double currentAngle = Math.atan2(bot.posZ - target.posZ, bot.posX - target.posX);
                double diff = Math.atan2(Math.sin(assignedAngle - currentAngle), Math.cos(assignedAngle - currentAngle));
                if (Math.abs(diff) > 0.35D) {
                    int desiredDir = diff >= 0.0D ? 1 : -1;
                    if (state.strafeDir != desiredDir) {
                        state.lastStrafeFlipTick = now;
                        state.strafeDir = desiredDir;
                        strafe = desiredDir * Math.abs(strafe);
                    }
                }
            }
        }
        if (bot.hurtTime > 0 && now - state.lastStrafeFlipTick >= 10L) {
            state.lastStrafeFlipTick = now;
            state.strafeDir = -state.strafeDir;
            strafe = -strafe;
        }

        double dx = target.posX - bot.posX;
        double dz = target.posZ - bot.posZ;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len > 0.001D) {
            double sx = (dz / len) * state.strafeDir;
            double sz = (-dx / len) * state.strafeDir;
            BlockPos lateralDest = new BlockPos(bot.posX + sx * 1.8D, bot.posY, bot.posZ + sz * 1.8D);
            boolean currentUnsafe = !isStrafeDestinationSafe(ctx, ctx.getWorld(), lateralDest, target)
                    || hasNearbyAlly(ctx, bot, lateralDest)
                    || ThreatFieldEvaluator.hasOtherEnemyNear(ctx, bot, lateralDest, target);
            if (currentUnsafe) {
                BlockPos oppositeDest = new BlockPos(bot.posX - sx * 1.8D, bot.posY, bot.posZ - sz * 1.8D);
                boolean oppositeSafe = isStrafeDestinationSafe(ctx, ctx.getWorld(), oppositeDest, target)
                        && !hasNearbyAlly(ctx, bot, oppositeDest)
                        && !ThreatFieldEvaluator.hasOtherEnemyNear(ctx, bot, oppositeDest, target);
                if (oppositeSafe && now - state.lastStrafeFlipTick >= 6L) {
                    state.lastStrafeFlipTick = now;
                    state.strafeDir = -state.strafeDir;
                    strafe = -strafe;
                    sx = -sx;
                    sz = -sz;
                    lateralDest = oppositeDest;
                } else {
                    strafe = 0.0F;
                }
            }
            double yawRad = Math.toRadians(bot.rotationYaw);
            double moveWorldX = (-Math.sin(yawRad)) * forward + (Math.cos(yawRad)) * strafe;
            double moveWorldZ = (Math.cos(yawRad)) * forward + (Math.sin(yawRad)) * strafe;
            if (allowSprintBunnyhop && bot.onGround
                    && com.x4yi.automata.movement.GroundEdgeGuard.isDirectionSafe(bot, moveWorldX, moveWorldZ, true)
                    && (forward > 0.8F || forward < -0.8F)) {
                bot.setSprinting(bot.getHunger() > 6.0F);
                bot.getJumpHelper().setJumping();
            } else if (!allowSprintBunnyhop) {
                bot.setSprinting(false);
            }
        }
        ctx.getMovement().applyDirectStrafe(forward, strafe, 1.15F);
    }

    private static boolean hasNearbyAlly(
            AutomatonAIContext ctx,
            EntityAutomaton self,
            BlockPos pos) {
        double cx = pos.getX() + 0.5D;
        double cy = pos.getY() + 0.5D;
        double cz = pos.getZ() + 0.5D;
        java.util.List<EntityLivingBase> friendlies = ctx.getNearbyFriendlies(6.0D);
        for (int i = 0, n = friendlies.size(); i < n; i++) {
            EntityLivingBase other = friendlies.get(i);
            if (!(other instanceof EntityAutomaton ally)
                    || ally == self
                    || !ally.isEntityAlive()
                    || ally.isFlightActive()) {
                continue;
            }
            if (Math.abs(ally.posY - cy) <= 1.8D) {
                double dx = ally.posX - cx;
                double dz = ally.posZ - cz;
                if (dx * dx + dz * dz <= 3.61D) {
                    return true;
                }
            }
        }
        return false;
    }

    static void handleCreeperEmergency(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase creeper,
            CombatJobSupport.CombatTacticsState state,
            double distSq,
            long now) {
        bot.resetActiveHand();
        state.bowChargeStartTick = -1L;
        equipShieldIfAvailable(bot);
        if (EquipmentSelector.isShieldItem(bot.getHeldItemOffhand())) {
            bot.setActiveHand(EnumHand.OFF_HAND);
        }
        ctx.getMovement().pausePathForCombatStrafe();
        ctx.getMovement().lookSmoothlyAt(creeper.posX, creeper.posY + creeper.getEyeHeight(), creeper.posZ);
        if (distSq <= 18.0D) {
            tryPlaceCreeperShieldBlock(ctx, bot, creeper);
        }
        float[] input = CombatJobSupport.computeCombatStrafeInput(distSq, false, true, false, state.strafeDir);
        applyCombatStrafe(ctx, bot, creeper, state, input[0], input[1], true, now);
    }

    private static void tryPlaceCreeperShieldBlock(AutomatonAIContext ctx, EntityAutomaton bot, EntityLivingBase creeper) {
        double dx = creeper.posX - bot.posX;
        double dz = creeper.posZ - bot.posZ;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.001D) {
            return;
        }
        BlockPos barrierPos = new BlockPos(bot.posX + (dx / len) * 1.1D, bot.posY, bot.posZ + (dz / len) * 1.1D);
        WorldServer world = ctx.getWorld();
        if (!world.isBlockLoaded(barrierPos) || !world.isAirBlock(barrierPos)) {
            return;
        }
        if (!EquipmentSelector.equipBuildingBlock(bot)) {
            return;
        }
        for (EnumFacing face : EnumFacing.VALUES) {
            BlockPos neighbor = barrierPos.offset(face);
            if (world.getBlockState(neighbor).getMaterial().isSolid()) {
                ctx.getMovement().lookAtBlockFace(neighbor, face.getOpposite());
                bot.swingArm(EnumHand.MAIN_HAND);
                EnumActionResult res = FakePlayerService.tryUseItemOnBlock(
                        world, bot, EnumHand.MAIN_HAND, neighbor, face.getOpposite(), 0.5F, 0.5F, 0.5F);
                if (res == EnumActionResult.SUCCESS) {
                    return;
                }
            }
        }
    }

    static void tryContextualStrafeJump(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state) {
        if (!bot.onGround) {
            return;
        }
        double dx = target.posX - bot.posX;
        double dz = target.posZ - bot.posZ;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.001D) {
            return;
        }
        int firstDir = state.strafeDir;
        int[] dirs = {firstDir, -firstDir};
        WorldServer world = ctx.getWorld();

        for (int dir : dirs) {
            double sx = (-dz / len) * dir;
            double sz = (dx / len) * dir;
            BlockPos dest = new BlockPos(bot.posX + sx * 2.5D, bot.posY, bot.posZ + sz * 2.5D);
            BlockPos farDest = new BlockPos(bot.posX + sx * 3.5D, bot.posY, bot.posZ + sz * 3.5D);
            if (com.x4yi.automata.movement.GroundEdgeGuard.isPointGroundSafe(world, bot.posX + sx * 1.2D, bot.posY, bot.posZ + sz * 1.2D)
                    && com.x4yi.automata.movement.GroundEdgeGuard.isPointGroundSafe(world, bot.posX + sx * 2.5D, bot.posY, bot.posZ + sz * 2.5D)
                    && com.x4yi.automata.movement.GroundEdgeGuard.isPointGroundSafe(world, bot.posX + sx * 3.5D, bot.posY, bot.posZ + sz * 3.5D)
                    && isStrafeDestinationSafe(ctx, world, dest, target)
                    && isStrafeDestinationSafe(ctx, world, farDest, target)) {
                bot.motionX += sx * 0.42D;
                bot.motionZ += sz * 0.42D;
                bot.getJumpHelper().setJumping();
                state.strafeDir = -dir;
                return;
            }
        }
    }

    static boolean isStrafeDestinationSafe(
            AutomatonAIContext ctx,
            WorldServer world,
            BlockPos dest,
            @Nullable EntityLivingBase currentTarget) {
        if (!world.isBlockLoaded(dest)
                || !world.isAirBlock(dest)
                || !world.isAirBlock(dest.up())) {
            return false;
        }
        boolean hasSafeGround = false;
        for (int drop = 1; drop <= 3; drop++) {
            BlockPos check = dest.down(drop);
            if (world.getBlockState(check).getMaterial().isLiquid()) {
                return false;
            }
            if (world.getBlockState(check).getMaterial().isSolid()) {
                hasSafeGround = true;
                break;
            }
        }
        if (!hasSafeGround) {
            return false;
        }
        double cx = dest.getX() + 0.5D;
        double cy = dest.getY() + 0.5D;
        double cz = dest.getZ() + 0.5D;
        java.util.List<EntityLivingBase> nearby = ctx.getNearbyLivingEntities(10.0D);
        for (int i = 0, n = nearby.size(); i < n; i++) {
            EntityLivingBase entity = nearby.get(i);
            if (entity == currentTarget || !entity.isEntityAlive()) {
                continue;
            }
            if (Math.abs(entity.posY - cy) <= 1.8D) {
                double dx = entity.posX - cx;
                double dz = entity.posZ - cz;
                if (dx * dx + dz * dz <= 4.0D && CombatTargetingService.isValidCombatCandidate(ctx, entity)) {
                    return false;
                }
            }
        }
        return true;
    }

    static boolean isDirectApproachWalkable(
            WorldServer world,
            EntityAutomaton bot,
            EntityLivingBase target,
            BlockPos.MutableBlockPos cursor) {
        double dx = target.posX - bot.posX;
        double dz = target.posZ - bot.posZ;
        double horizDist = Math.sqrt(dx * dx + dz * dz);
        if (horizDist <= 0.45D) {
            return true;
        }
        int samples = Math.max(1, (int) Math.ceil(horizDist / 0.75D));
        int baseY = net.minecraft.util.math.MathHelper.floor(bot.posY + 0.1D);
        for (int i = 1; i <= samples; i++) {
            double t = (double) i / (samples + 1);
            int bx = net.minecraft.util.math.MathHelper.floor(bot.posX + dx * t);
            int bz = net.minecraft.util.math.MathHelper.floor(bot.posZ + dz * t);
            cursor.setPos(bx, baseY, bz);
            if (!world.isBlockLoaded(cursor)) {
                return false;
            }
            net.minecraft.block.state.IBlockState feetState = world.getBlockState(cursor);
            byte feetType = com.x4yi.automata.movement.CellClassifier.classify(world, cursor, feetState);
            if (feetType == com.x4yi.automata.navigation.BlockCellType.HAZARD
                    || feetType == com.x4yi.automata.navigation.BlockCellType.WATER
                    || feetType == com.x4yi.automata.navigation.BlockCellType.TALL_OBSTACLE) {
                return false;
            }
            int headOffset = 1;
            if (feetType == com.x4yi.automata.navigation.BlockCellType.SOLID
                    || feetType == com.x4yi.automata.navigation.BlockCellType.LOW_SOLID
                    || feetType == com.x4yi.automata.navigation.BlockCellType.UNBREAKABLE) {
                AxisAlignedBB box = feetState.getCollisionBoundingBox(world, cursor);
                if (box == null || box.maxY > 0.60D) {
                    return false;
                }
                headOffset = 2;
            }
            for (int h = 1; h <= headOffset; h++) {
                cursor.setPos(bx, baseY + h, bz);
                if (!com.x4yi.automata.movement.CellClassifier.isAir(world, cursor)) {
                    return false;
                }
            }
            boolean hasFloor = false;
            for (int drop = 1; drop <= 2; drop++) {
                cursor.setPos(bx, baseY - drop, bz);
                net.minecraft.block.state.IBlockState floorState = world.getBlockState(cursor);
                byte floorType = com.x4yi.automata.movement.CellClassifier.classify(world, cursor, floorState);
                if (floorType == com.x4yi.automata.navigation.BlockCellType.HAZARD
                        || floorType == com.x4yi.automata.navigation.BlockCellType.WATER
                        || floorType == com.x4yi.automata.navigation.BlockCellType.TALL_OBSTACLE) {
                    return false;
                }
                if (floorType == com.x4yi.automata.navigation.BlockCellType.SOLID
                        || floorType == com.x4yi.automata.navigation.BlockCellType.LOW_SOLID
                        || floorType == com.x4yi.automata.navigation.BlockCellType.UNBREAKABLE) {
                    hasFloor = true;
                    break;
                }
            }
            if (!hasFloor) {
                return false;
            }
        }
        return true;
    }

    static boolean isAxeOrSlowCritWeapon(EntityAutomaton bot) {
        return EquipmentSelector.isAxe(bot.getHeldItemMainhand()) || bot.getAttackCooldownPeriodTicks() >= 18.0D;
    }

    static void equipShieldIfAvailable(EntityAutomaton bot) {
        long worldTime = bot.world != null ? bot.world.getTotalWorldTime() : 0L;
        com.x4yi.automata.ai.OffhandPolicy.applyOffhand(bot, true, worldTime);
    }

    static void unequipOffhandForTwoHanded(EntityAutomaton bot) {
        com.x4yi.automata.ai.OffhandPolicy.unequipOffhand(bot);
    }
}

