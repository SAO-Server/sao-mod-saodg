package cn.saodg.domain.puzzle;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static cn.saodg.domain.puzzle.DeltaStarWiring.Terminal.*;
import static org.junit.jupiter.api.Assertions.*;

class DeltaStarWiringTest {




    @Test void onlyTheIsolatedThreeDeltaBridgesPassDeltaValidation() {
        for (int u = 0; u < 4; u++) { for (int v = 0; v < 4; v++) { for (int w = 0; w < 4; w++) {
            assertEquals(u == 0 && v == 0 && w == 0, DeltaStarWiring.isDelta(DeltaStarWiring.bridges(List.of(u, v, w))));
        } } }
        var grounded = new java.util.ArrayList<>(DeltaStarWiring.bridges(List.of(0, 0, 0)));
        grounded.add(wire(U2, STAR)); assertFalse(DeltaStarWiring.isDelta(grounded));
    }
    private static DeltaStarWiring.Bridge wire(DeltaStarWiring.Terminal a, DeltaStarWiring.Terminal b) {
        return new DeltaStarWiring.Bridge(a, b);
    }

    @Test void initialDeltaUsesTheThreeCrossWindingBridges() {
        assertEquals(List.of(wire(U2, V1), wire(V2, W1), wire(W2, U1)), DeltaStarWiring.bridges(List.of(0, 0, 0)));
        assertFalse(DeltaStarWiring.isStar(DeltaStarWiring.bridges(List.of(0, 0, 0))));
        assertEquals(List.of(0, 0, 0), DeltaStarWiring.starConnections(List.of(0, 0, 0)));
    }

    @Test void starRequiresCommonEndsAndThreeSeparateSupplyStarts() {
        assertTrue(DeltaStarWiring.isStar(List.of(wire(U2, V2), wire(W2, V2))));
        assertTrue(DeltaStarWiring.isStar(List.of(wire(STAR, W2), wire(V2, STAR), wire(STAR, U2))));
        assertFalse(DeltaStarWiring.isStar(List.of(wire(U2, U1), wire(V2, U1), wire(W2, U1))));
        assertFalse(DeltaStarWiring.isStar(List.of(wire(U2, STAR), wire(V2, STAR))));
        assertFalse(DeltaStarWiring.isStar(List.of(wire(U2, V2), wire(V2, W2), wire(U1, V1))));
        assertFalse(DeltaStarWiring.isStar(List.of(wire(U2, STAR), wire(V2, STAR), wire(W2, STAR), wire(STAR, W1))));
    }

    @Test void all64SwitchPositionsHaveExactlyOneValidStarConfiguration() {
        int solutions = 0;
        for (int u = 0; u < 4; u++) { for (int v = 0; v < 4; v++) { for (int w = 0; w < 4; w++) {
            var state = List.of(u, v, w);
            boolean expected = u == 2 && v == 2 && w == 2;
            assertEquals(expected, DeltaStarWiring.isStar(DeltaStarWiring.bridges(state)), state.toString());
            if (expected) { solutions++; }
        } } }
        assertEquals(1, solutions);
        assertTrue(DeltaStarWiring.bridges(List.of(1, 1, 1)).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> DeltaStarWiring.target(3, 0));
        assertThrows(IllegalArgumentException.class, () -> DeltaStarWiring.target(0, 4));
        assertThrows(IllegalArgumentException.class, () -> wire(U1, U1));
        assertThrows(IllegalArgumentException.class, () -> wire(null, U1));
    }



}
