package com.x4yi.automata.movement.construction;

public enum PlaceFailReason {
    NONE,
    UNLOADED,
    NO_BLOCKS,
    COOLDOWN,
    CLAIM_DENIED,
    ENTITY_BLOCKING,
    SELF_INTERSECT,
    NO_SUPPORT_FACE,
    OUT_OF_REACH,
    NO_LOS,
    NOT_AIMED,
    USE_REJECTED,
    NOT_SOLID_AFTER
}
