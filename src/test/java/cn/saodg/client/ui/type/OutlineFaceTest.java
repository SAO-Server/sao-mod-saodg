package cn.saodg.client.ui.type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class OutlineFaceTest {
    private static OutlineFace face() throws Exception {
        try (InputStream in = OutlineFaceTest.class.getResourceAsStream("/assets/saodg/typeface/rounded-menu.bin")) {
            assertNotNull(in, "font file");
            return OutlineFace.read(in);
        }
    }

    @Test void everyCharacterInOurLanguageFileIsInTheFace() throws Exception {
        var face = face(); var missing = new TreeSet<Integer>();
        try (InputStream in = OutlineFaceTest.class.getResourceAsStream("/assets/saodg/lang/zh_cn.json")) {
            new String(in.readAllBytes(), StandardCharsets.UTF_8).codePoints().filter(cp -> cp >= 0x20 && face.glyph(cp) < 0).forEach(missing::add);
        }
        assertEquals(new TreeSet<Integer>(), missing);
    }

    @Test void ideographsTakeOneEmAndLatinIsProportional() throws Exception {
        var face = face();
        assertEquals(face.unitsPerEm(), face.advance(face.glyph('宫')));
        assertTrue(face.advance(face.glyph('i')) < face.advance(face.glyph('M')));
    }

    @Test void rastersInkAndLeavesTheSpaceEmpty() throws Exception {
        var face = face(); var raster = new OutlineFace.Raster();
        assertFalse(face.raster(face.glyph(' '), .022F, raster));
        assertTrue(face.raster(face.glyph('完'), .022F, raster));
        assertTrue(raster.width > 10 && raster.width < 30 && raster.height > 10 && raster.height < 30);
        int ink = 0; for (int i = 0; i < raster.width * raster.height; i++) { ink += raster.alpha[i] & 255; }
        assertTrue(ink > 0);
    }

    @Test void theLicenceTravelsWithTheFont() throws Exception {
        try (InputStream in = OutlineFaceTest.class.getResourceAsStream("/assets/saodg/typeface/OFL-resource-han-rounded.txt")) {
            assertNotNull(in, "OFL notice");
            assertTrue(new String(in.readAllBytes(), StandardCharsets.UTF_8).contains("SIL Open Font License"));
        }
    }
}
