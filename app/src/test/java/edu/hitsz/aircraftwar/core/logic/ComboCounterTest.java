package edu.hitsz.aircraftwar.core.logic;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import edu.hitsz.aircraftwar.core.config.GameConfig;

/**
 * 连击窗口单测：窗口内递增、超窗口重置、最高值保留、刚好等于窗口也算连击。
 */
public class ComboCounterTest {

    private static final long WINDOW = GameConfig.COMBO_WINDOW_MS;

    @Test
    public void killsInsideWindowBuildCombo() {
        ComboCounter counter = new ComboCounter();
        counter.onKill(1_000L);
        counter.onKill(1_000L + WINDOW);
        counter.onKill(1_000L + WINDOW + 500L);

        assertEquals(3, counter.current());
        assertEquals(3, counter.max());
    }

    @Test
    public void killOutsideWindowResetsToSingle() {
        ComboCounter counter = new ComboCounter();
        counter.onKill(1_000L);
        counter.onKill(1_000L + WINDOW + 1L);

        assertEquals(1, counter.current());
        assertEquals(1, counter.max());
    }

    @Test
    public void maxIsKeptAcrossResets() {
        ComboCounter counter = new ComboCounter();
        for (int i = 0; i < 5; i++) {
            counter.onKill(i * 500L);
        }
        counter.onKill(60_000L); // 断了

        assertEquals(1, counter.current());
        assertEquals(5, counter.max());
    }

    @Test
    public void multiplierGrowsWithComboAndCaps() {
        assertEquals(1.0, ComboCounter.multiplierFor(0), 1e-9);
        assertEquals(1.0, ComboCounter.multiplierFor(1), 1e-9);
        assertEquals(1.05, ComboCounter.multiplierFor(2), 1e-9);
        assertEquals(1.45, ComboCounter.multiplierFor(10), 1e-9);
        assertEquals(1.5, ComboCounter.multiplierFor(11), 1e-9);
        assertEquals(1.5, ComboCounter.multiplierFor(99), 1e-9);
        assertEquals(50, ComboCounter.bonusPercentFor(18));
    }

    @Test
    public void resetClearsEverything() {
        ComboCounter counter = new ComboCounter();
        counter.onKill(1_000L);
        counter.onKill(1_500L);
        counter.reset();

        assertEquals(0, counter.current());
        assertEquals(0, counter.max());
    }
}
