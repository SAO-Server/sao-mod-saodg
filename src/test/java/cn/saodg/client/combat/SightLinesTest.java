package cn.saodg.client.combat;

import cn.saodg.client.LightBrush;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SightLinesTest {
    private static final List<LightBrush.Body> GUARD = List.of(new LightBrush.Body(new Vec3(0, 0, 10), .6, 1));

    @Test void onlyWhatHangsInFrontOfSomeoneAliveThinsOut() {
        assertEquals(SightLines.LEFT, SightLines.left(new Vec3(0, 0, 5), GUARD), 1.0E-4); assertEquals(1, SightLines.left(new Vec3(0, 0, 12), GUARD), 1.0E-4, "behind the body"); assertEquals(1, SightLines.left(new Vec3(1.5, 0, 5), GUARD), 1.0E-4, "beside it");
        assertEquals(1, SightLines.left(new Vec3(0, 0, 5), List.of()));
        float last = SightLines.LEFT - .001F; for (double side = 0; side < 1; side += .025) { float left = SightLines.left(new Vec3(side, 0, 5), GUARD); assertTrue(left >= last - 1.0E-4); assertTrue(left - last < .25F, "no cut edge"); last = left; }
    }
    @Test void aBlowHidesWhatItHitsForThreeTicksAtMost() { assertEquals(0, SightLines.open(2)); assertTrue(SightLines.open(3.6F) > .4F); assertEquals(1, SightLines.open(5)); }
}
