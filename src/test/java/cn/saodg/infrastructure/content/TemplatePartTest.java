package cn.saodg.infrastructure.content;

import cn.saodg.domain.layout.Point;
import cn.saodg.infrastructure.content.DungeonContent.Part;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class TemplatePartTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void preservesAuthoredOrderAirAndMetadataWithoutSharingMutableBlocks(boolean extended) {
        var source = new CompoundTag(); var palette = new ListTag(); var blocks = new ListTag();
        for (String name : new String[]{"minecraft:air", "minecraft:stone"}) {
            var state = new CompoundTag(); state.putString("Name", name); palette.add(state);
        }
        int[][] authored = {{47, 19, 31, 1}, {2, 46, 7, 0}, {30, 0, 44, 1}};
        for (int[] entry : authored) {
            var block = new CompoundTag(); var pos = new ListTag();
            for (int i = 0; i < 3; i++) { pos.add(IntTag.valueOf(entry[i])); }
            block.put("pos", pos); block.putInt("state", entry[3]); blocks.add(block);
        }
        if (extended) { blocks.getCompound(1).putString("annotation", "preserve"); }
        source.put("palette", palette); source.put("blocks", blocks); source.putInt("DataVersion", 3465);
        var expected = source.copy();
        var part = new Part(new ResourceLocation("saodg", "fixture"), new Point(0, 0, 0), source);
        blocks.clear();
        var placement = part.placement();
        assertEquals(palette, placement.palette());
        assertEquals(authored.length, placement.blocks().length);
        for (int i = 0; i < authored.length; i++) {
            int block = placement.blocks()[i];
            assertArrayEquals(authored[i], new int[]{Part.Placement.x(block), Part.Placement.y(block),
                    Part.Placement.z(block), Part.Placement.state(block)});
        }
        placement.blocks()[0] = 0; placement.palette().clear();
        assertEquals(expected, part.nbt());
    }
}
