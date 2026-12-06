package com.x4yi.automata.ai.jobs;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ProjectileDodgeControllerTest {

    @Test
    void computesPerpendicularDodgeVectorForIncomingProjectile() {
        double[] dodge = ProjectileDodgeController.computeLateralDodgeVector(
                5.0D, 0.3D,
                0.0D, 0.0D,
                1.0D, 0.0D);
        assertNotNull(dodge);
        assertEquals(0.0D, dodge[0], 1e-6);
        assertEquals(1.0D, dodge[1], 1e-6);
    }

    @Test
    void ignoresProjectilesMovingAwayOrFarOffTarget() {
        assertNull(ProjectileDodgeController.computeLateralDodgeVector(
                5.0D, 0.0D,
                0.0D, 0.0D,
                -1.0D, 0.0D));

        assertNull(ProjectileDodgeController.computeLateralDodgeVector(
                5.0D, 4.0D,
                0.0D, 0.0D,
                1.0D, 0.0D));
    }

    @Test
    void ignoresProjectilesPassingOverheadOrToTheSideForAnotherTarget() {
        assertNull(ProjectileDodgeController.computeLateralDodgeVector3D(
                5.0D, 0.0D, 0.0D,
                0.30D, 1.8D,
                0.0D, 2.8D, 0.0D,
                1.0D, 0.0D, 0.0D));

        assertNull(ProjectileDodgeController.computeLateralDodgeVector3D(
                5.0D, 0.0D, 1.2D,
                0.30D, 1.8D,
                0.0D, 1.0D, 0.0D,
                1.0D, 0.0D, 0.0D));

        assertNull(ProjectileDodgeController.computeLateralDodgeVector3D(
                9.0D, 0.0D, 0.0D,
                0.30D, 1.8D,
                0.0D, 1.0D, 0.0D,
                0.2D, 0.0D, 0.0D));
    }

    @Test
    void dodgesProjectileOnTrue3dCollisionCourse() {
        double[] dodge = ProjectileDodgeController.computeLateralDodgeVector3D(
                5.0D, 0.0D, 0.25D,
                0.30D, 1.8D,
                0.0D, 1.0D, 0.0D,
                1.0D, 0.0D, 0.0D);
        assertNotNull(dodge);
        assertEquals(0.0D, dodge[0], 1e-6);
        assertEquals(1.0D, dodge[1], 1e-6);
    }
}

