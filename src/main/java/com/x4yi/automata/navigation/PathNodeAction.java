
package com.x4yi.automata.navigation;

public final class PathNodeAction {

    public static final byte WALK = 0;
    public static final byte JUMP = 1;
    public static final byte SPRINT_JUMP = 2;
    public static final byte FALL = 3;
    public static final byte PILLAR_UP = 4;
    public static final byte BRIDGE = 5;
    public static final byte BREAK_THROUGH = 6;
    public static final byte FLY = 7;
    public static final byte GLIDE_DOWN = 8;
    public static final byte BRIDGE_DIAGONAL = 9;
    public static final byte STAIR_UP = 10;

    private PathNodeAction() {}

    public static boolean isTerrainEdit(byte action) {
        return action == PILLAR_UP
                || action == BRIDGE
                || action == BRIDGE_DIAGONAL
                || action == STAIR_UP
                || action == BREAK_THROUGH;
    }

    public static boolean isScaffoldAction(byte action) {
        return action == PILLAR_UP
                || action == BRIDGE
                || action == BRIDGE_DIAGONAL
                || action == STAIR_UP;
    }

    public static int scaffoldBlocksForAction(byte action) {
        if (action == BRIDGE_DIAGONAL || action == STAIR_UP) {
            return 2;
        }
        if (action == BRIDGE || action == PILLAR_UP) {
            return 1;
        }
        return 0;
    }
}

