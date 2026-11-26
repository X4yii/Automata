package com.x4yi.automata.ai.jobs;

import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.EnumCreatureType;
import net.minecraft.entity.IEntityOwnable;
import net.minecraft.entity.INpc;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.monster.EntityEnderman;
import net.minecraft.entity.monster.EntityGolem;
import net.minecraft.entity.monster.EntityPigZombie;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.entity.passive.EntityWolf;
import net.minecraft.entity.passive.IAnimals;
import net.minecraft.entity.player.EntityPlayer;

import com.x4yi.automata.config.IntegrationOverrides;
import com.x4yi.automata.entity.EntityAutomaton;

public final class EntityRelationClassifier {

    private EntityRelationClassifier() {}

    public static boolean isFriendlyToBot(EntityAutomaton bot, @Nullable Entity entity) {
        if (entity == null) {
            return false;
        }
        if (entity == bot) {
            return true;
        }
        if (entity instanceof EntityAutomaton other) {
            return bot.isAlliedWith(other);
        }
        UUID ownerUuid = bot.getOwnerUuid();
        if (entity instanceof EntityPlayer player) {
            if (ownerUuid != null && ownerUuid.equals(player.getUniqueID())) {
                return true;
            }
            EntityPlayer owner = resolveOwnerPlayer(bot, ownerUuid);
            if (owner != null && owner.isOnSameTeam(player)) {
                return true;
            }
        }
        if (entity instanceof IEntityOwnable ownable) {
            UUID petOwner = ownable.getOwnerId();
            if (petOwner != null && ownerUuid != null && petOwner.equals(ownerUuid)) {
                return true;
            }
            Entity ownerEntity = ownable.getOwner();
            if (ownerEntity != null) {
                EntityPlayer botOwner = resolveOwnerPlayer(bot, ownerUuid);
                if (botOwner != null && botOwner.isOnSameTeam(ownerEntity)) {
                    return true;
                }
            }
        }
        return bot.isOnSameTeam(entity);
    }

    public static boolean isTargetingTeam(EntityLivingBase candidate, EntityAutomaton bot) {
        if (candidate instanceof EntityLiving living) {
            EntityLivingBase attackTarget = living.getAttackTarget();
            if (attackTarget != null && isFriendlyToBot(bot, attackTarget)) {
                return true;
            }
        }
        EntityLivingBase revenge = candidate.getRevengeTarget();
        return revenge != null && isFriendlyToBot(bot, revenge);
    }

    public static boolean isAngryOrTargetingTeam(EntityLivingBase candidate, EntityAutomaton bot) {
        if (isFriendlyToBot(bot, candidate)) {
            return false;
        }
        if (isTargetingTeam(candidate, bot)) {
            return true;
        }
        if (candidate instanceof EntityEnderman enderman && enderman.isScreaming()) {
            return true;
        }
        if (candidate instanceof EntityPigZombie pigman && pigman.isAngry()) {
            return true;
        }
        return candidate instanceof EntityWolf wolf && wolf.isAngry();
    }

    public static boolean isHostileCandidate(EntityLivingBase candidate, EntityAutomaton bot) {
        if (isFriendlyToBot(bot, candidate)) {
            return false;
        }
        if (candidate instanceof IMob || candidate == bot.getRevengeTarget() || isTargetingTeam(candidate, bot)) {
            return true;
        }
        if (candidate.isCreatureType(EnumCreatureType.MONSTER, false)) {
            return true;
        }
        IntegrationOverrides.EntityTacticOverride ov =
                IntegrationOverrides.getEntityOverride(EntityList.getKey(candidate));
        if (ov != null && !ov.ignore() && ov.threatWeightMultiplier() > 1.0D) {
            return true;
        }
        return candidate instanceof EntityLiving
                && candidate.getEntityAttribute(SharedMonsterAttributes.ATTACK_DAMAGE) != null
                && !(candidate instanceof IAnimals)
                && !(candidate instanceof INpc)
                && !(candidate instanceof EntityVillager)
                && !(candidate instanceof EntityGolem)
                && !(candidate instanceof IEntityOwnable)
                && !(candidate instanceof EntityAutomaton);
    }

    @Nullable
    private static EntityPlayer resolveOwnerPlayer(EntityAutomaton bot, @Nullable UUID ownerUuid) {
        if (ownerUuid == null || bot.world == null) {
            return null;
        }
        return bot.world.getPlayerEntityByUUID(ownerUuid);
    }
}
