package com.x4yi.automata.compat;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class ModdedCapabilityHelperTest {

    @Test
    void handlesNullInputsSafelyWithoutBootstrap() {
        assertFalse(ModdedCapabilityHelper.isWaterContainer(null));
        assertFalse(ModdedCapabilityHelper.isCultivatedFarmland(null, null, null));
        assertFalse(ModdedCapabilityHelper.isAerialThreatKinematic(null));
    }
}
