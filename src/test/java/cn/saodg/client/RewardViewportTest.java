package cn.saodg.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RewardViewportTest {
    @Test void capturedOpeningAndResultFitAfterShrinkingAndChangingGuiScale() {
        for (int[] size : new int[][] {{640, 360}, {427, 240}, {284, 160}, {214, 120}, {960, 540}}) {
            for (float canvasHeight : new float[] {304, 350}) {
                var view = RewardViewport.fit(size[0], size[1], 160, 28, 320, canvasHeight);
                assertTrue(view.screenX(160) >= 5.99);
                assertTrue(view.screenY(28) >= 5.99);
                assertTrue(view.screenX(480) <= size[0] - 5.99);
                assertTrue(view.screenY(28 + canvasHeight) <= size[1] - 5.99);
                assertEquals(size[0] / 2.0, view.screenX(320), .001);
                assertEquals(size[1] / 2.0, view.screenY(28 + canvasHeight / 2), .001);
            }
        }
    }

    @Test void scaledHitTargetsFollowThePaintedCanvas() {
        for (int[] size : new int[][] {{640, 360}, {284, 160}, {960, 540}}) {
            var view = RewardViewport.fit(size[0], size[1], 160, 28, 320, 304);
            // The skip tick and the lifted chest retain exactly the same hit coordinates after a resize.
            for (double[] point : new double[][] {{175, 43}, {320, 123}, {480, 332}}) {
                assertEquals(point[0], view.localX(view.screenX(point[0])), .001);
                assertEquals(point[1], view.localY(view.screenY(point[1])), .001);
            }
        }
    }
}
