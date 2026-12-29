package com.x4yi.automata.movement.construction;

import com.x4yi.automata.navigation.PathNodeAction;

public enum ScaffoldShape {

    BRIDGE(PathNodeAction.BRIDGE, 1, 7.5F, 1.5F, false),
    DIAGONAL_BRIDGE(PathNodeAction.BRIDGE_DIAGONAL, 2, 10.5F, 2.2F, false),
    STAIR_UP(PathNodeAction.STAIR_UP, 2, 11.0F, 5.5F, false),
    PILLAR(PathNodeAction.PILLAR_UP, 1, 9.0F, 0.0F, true),
    PLATFORM_PILLAR(PathNodeAction.PILLAR_UP, 2, 13.5F, 2.5F, false);

    private final byte pathAction;
    private final int blockCost;
    private final float baseCost;
    private final float sharedUseBonus;
    private final boolean leavesFollowersStranded;

    ScaffoldShape(
            byte pathAction,
            int blockCost,
            float baseCost,
            float sharedUseBonus,
            boolean leavesFollowersStranded) {
        this.pathAction = pathAction;
        this.blockCost = blockCost;
        this.baseCost = baseCost;
        this.sharedUseBonus = sharedUseBonus;
        this.leavesFollowersStranded = leavesFollowersStranded;
    }

    public byte getPathAction() {
        return pathAction;
    }

    public int getBlockCost() {
        return blockCost;
    }

    public float getBaseCost() {
        return baseCost;
    }

    public float getSharedUseBonus() {
        return sharedUseBonus;
    }

    public boolean leavesFollowersStranded() {
        return leavesFollowersStranded;
    }
}
