package com.x4yi.automata.ai.jobs;

import com.x4yi.automata.ai.jobs.SrpTacticalClassifier.SrpCombatProfile;
import com.x4yi.automata.ai.jobs.SrpTacticalClassifier.SrpParasiteArchetype;
import net.minecraft.util.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SrpTacticalClassifierTest {

    @Test
    void classifiesSrpArchetypesFromRegistryAndCapabilities() {
        SrpCombatProfile yelloweye = SrpTacticalClassifier.classifyByMetadata(
                new ResourceLocation("srparasites", "pri_yelloweye"), true, true, false, false);
        assertEquals(SrpParasiteArchetype.FLYING_SKIRMISHER, yelloweye.archetype());
        assertTrue(yelloweye.waitForLandingWhenMelee());
        assertTrue(yelloweye.dodgeProjectiles());
        assertTrue(yelloweye.prioritizeCritOnLanding());

        SrpCombatProfile bomber = SrpTacticalClassifier.classifyByMetadata(
                new ResourceLocation("srparasites", "carrier_heavy"), false, false, false, false);
        assertEquals(SrpParasiteArchetype.SUICIDE_BOMBER, bomber.archetype());
        assertTrue(bomber.fleeWhenSwelling());

        SrpCombatProfile swellingOther = SrpTacticalClassifier.classifyByMetadata(
                new ResourceLocation("srparasites", "pri_longarms"), false, false, false, true);
        assertEquals(SrpParasiteArchetype.SUICIDE_BOMBER, swellingOther.archetype());

        assertEquals(
                SrpParasiteArchetype.TRAPPER_PULLER,
                SrpTacticalClassifier.classifyByMetadata(
                        new ResourceLocation("srparasites", "pri_arachnida"), false, false, true, false).archetype());
        assertEquals(
                SrpParasiteArchetype.RANGED_ARTILLERY,
                SrpTacticalClassifier.classifyByMetadata(
                        new ResourceLocation("srparasites", "pri_summoner"), false, true, false, false).archetype());
        assertEquals(
                SrpParasiteArchetype.AOE_TOXIC_AURA,
                SrpTacticalClassifier.classifyByMetadata(
                        new ResourceLocation("srparasites", "pri_reeker"), false, false, false, false).archetype());
        assertEquals(
                SrpParasiteArchetype.BLINK_RUSHER,
                SrpTacticalClassifier.classifyByMetadata(
                        new ResourceLocation("srparasites", "kirin"), false, false, false, false).archetype());
        assertEquals(
                SrpParasiteArchetype.NEXUS_STATIC,
                SrpTacticalClassifier.classifyByMetadata(
                        new ResourceLocation("srparasites", "beckon_si"), false, false, false, false).archetype());

        SrpCombatProfile host = SrpTacticalClassifier.classifyByMetadata(
                new ResourceLocation("srparasites", "hostii"), false, true, false, false);
        assertEquals(SrpParasiteArchetype.HOST_SPAWNER_AOE, host.archetype());
        assertTrue(host.isHighPriorityFocusTarget());
        assertTrue(host.useShieldOnCooldown());

        SrpCombatProfile mangler = SrpTacticalClassifier.classifyByMetadata(
                new ResourceLocation("srparasites", "mangler"), false, false, false, false);
        assertEquals(SrpParasiteArchetype.SWARM_RUSHER, mangler.archetype());
        assertTrue(mangler.isHighPriorityFocusTarget());
    }

    @Test
    void identifiesSrpProjectilesExplosivesAndAreaHazards() {
        assertTrue(SrpTacticalClassifier.isSrpProjectileId(new ResourceLocation("srparasites", "salivaball")));
        assertTrue(SrpTacticalClassifier.isSrpProjectileId(new ResourceLocation("srparasites", "pullingball")));
        assertTrue(SrpTacticalClassifier.isSrpProjectileId(new ResourceLocation("srparasites", "homming")));
        assertFalse(SrpTacticalClassifier.isSrpProjectileId(new ResourceLocation("minecraft", "arrow")));

        assertTrue(SrpTacticalClassifier.isSrpExplosiveId(new ResourceLocation("srparasites", "orbboom")));
        assertTrue(SrpTacticalClassifier.isSrpExplosiveId(new ResourceLocation("srparasites", "nadeball")));

        assertTrue(SrpTacticalClassifier.isSrpAreaHazardId(new ResourceLocation("srparasites", "cloudtoxic")));
        assertTrue(SrpTacticalClassifier.isSrpAreaHazardId(new ResourceLocation("srparasites", "waveshock")));
    }
}

