package com.x4yi.automata.ai;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.ToDoubleFunction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UtilityArbiterTest {

    private enum Mode {
        EMERGENCY,
        TACTICAL,
        DEFAULT
    }

    private static final class State {
        double emergency;
        double tactical;
        double base;
    }

    @Test
    void appliesHysteresisAndBypassesOnCriticalOverride() {
        Map<Mode, ToDoubleFunction<State>> scorers = new EnumMap<>(Mode.class);
        scorers.put(Mode.EMERGENCY, s -> s.emergency);
        scorers.put(Mode.TACTICAL, s -> s.tactical);
        scorers.put(Mode.DEFAULT, s -> s.base);
        UtilityArbiter<Mode, State> arbiter = new UtilityArbiter<>(Mode.class, scorers);

        State s = new State();
        s.base = 45.0D;
        s.tactical = 50.0D;
        assertEquals(Mode.DEFAULT, arbiter.selectBest(s, Mode.DEFAULT, 10.0D, 90.0D, Mode.DEFAULT));

        s.tactical = 60.0D;
        assertEquals(Mode.TACTICAL, arbiter.selectBest(s, Mode.DEFAULT, 10.0D, 90.0D, Mode.DEFAULT));

        s.tactical = 92.0D;
        s.emergency = 95.0D;
        assertEquals(Mode.EMERGENCY, arbiter.selectBest(s, Mode.TACTICAL, 10.0D, 90.0D, Mode.DEFAULT));

        s.emergency = Double.NaN;
        s.tactical = Double.POSITIVE_INFINITY;
        s.base = 45.0D;
        assertEquals(Mode.DEFAULT, arbiter.selectBest(s, Mode.TACTICAL, Double.NaN, 90.0D, Mode.DEFAULT));
    }
}
