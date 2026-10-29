package cn.saodg.infrastructure.content;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Sparse authoring layers become one immutable, full-volume runtime part. */
public final class LayeredRoomTemplate {
    public static CompoundTag compose(CompoundTag body, CompoundTag walls) {
        int[] size = dimensions(body);
        if (!Arrays.equals(size, dimensions(walls))) { throw new IllegalArgumentException("body and wall template sizes differ"); }
        int volume = size[0] * size[1] * size[2];
        int[] states = new int[volume]; boolean[] occupied = new boolean[volume];
        var palette = new ListTag(); var air = new CompoundTag(); air.putString("Name", "minecraft:air"); palette.add(air);
        Map<CompoundTag, Integer> indices = new LinkedHashMap<>(); indices.put(air, 0);
        for (CompoundTag layer : new CompoundTag[]{body, walls}) {
            var entries = layer.getList("palette", Tag.TAG_COMPOUND); int[] mapped = new int[entries.size()];
            for (int index = 0; index < entries.size(); index++) {
                var state = entries.getCompound(index); validateState(state);
                Integer target = indices.get(state);
                if (target == null) {
                    if (palette.size() >= 4096) { throw new IllegalArgumentException("combined layer palette exceeds limit"); }
                    target = palette.size(); var copy = state.copy(); indices.put(copy, target); palette.add(copy);
                }
                mapped[index] = target;
            }
            var blocks = layer.getList("blocks", Tag.TAG_COMPOUND);
            if (blocks.size() > volume) { throw new IllegalArgumentException("excess sparse layer blocks"); }
            for (Tag value : blocks) {
                var block = (CompoundTag) value;
                if (block.contains("nbt") || !block.contains("state", Tag.TAG_INT) || !block.contains("pos", Tag.TAG_LIST)) {
                    throw new IllegalArgumentException("invalid sparse block or block entity");
                }
                var pos = block.getList("pos", Tag.TAG_INT); int state = block.getInt("state");
                if (pos.size() != 3 || state < 0 || state >= mapped.length || pos.getInt(0) < 0 || pos.getInt(0) >= size[0]
                        || pos.getInt(1) < 0 || pos.getInt(1) >= size[1] || pos.getInt(2) < 0 || pos.getInt(2) >= size[2]) {
                    throw new IllegalArgumentException("sparse block position or palette index outside bounds");
                }
                String name = entries.getCompound(state).getString("Name");
                if (java.util.Set.of("minecraft:air", "minecraft:cave_air", "minecraft:void_air").contains(name)) {
                    throw new IllegalArgumentException("sparse layers must omit air positions");
                }
                int coordinate = (pos.getInt(0) * size[1] + pos.getInt(1)) * size[2] + pos.getInt(2);
                if (occupied[coordinate]) { throw new IllegalArgumentException("duplicate or overlapping body/wall coordinates"); }
                occupied[coordinate] = true; states[coordinate] = mapped[state];
            }
        }
        var blocks = new ListTag();
        for (int x = 0; x < size[0]; x++) { for (int y = 0; y < size[1]; y++) { for (int z = 0; z < size[2]; z++) {
            var block = new CompoundTag(); var pos = new ListTag(); pos.add(IntTag.valueOf(x)); pos.add(IntTag.valueOf(y)); pos.add(IntTag.valueOf(z));
            block.put("pos", pos); block.putInt("state", states[(x * size[1] + y) * size[2] + z]); blocks.add(block);
        } } }
        var result = new CompoundTag(); var dimensions = new ListTag(); for (int axis : size) { dimensions.add(IntTag.valueOf(axis)); }
        result.putInt("DataVersion", 3465); result.put("size", dimensions); result.put("palette", palette);
        result.put("blocks", blocks); result.put("entities", new ListTag()); return result;
    }

    private static int[] dimensions(CompoundTag layer) {
        if (!layer.contains("DataVersion", Tag.TAG_INT) || layer.getInt("DataVersion") != 3465 || layer.contains("palettes")
                || !layer.contains("entities", Tag.TAG_LIST) || !((ListTag) layer.get("entities")).isEmpty()
                || !layer.contains("palette", Tag.TAG_LIST) || !layer.contains("blocks", Tag.TAG_LIST)) {
            throw new IllegalArgumentException("unsafe or unsupported sparse structure header");
        }
        var size = layer.getList("size", Tag.TAG_INT); var palette = (ListTag) layer.get("palette"); var blocks = (ListTag) layer.get("blocks");
        if (size.size() != 3 || palette.isEmpty() || palette.size() > 4096 || palette.getElementType() != Tag.TAG_COMPOUND
                || !blocks.isEmpty() && blocks.getElementType() != Tag.TAG_COMPOUND) { throw new IllegalArgumentException("invalid sparse lists"); }
        int[] result = {size.getInt(0), size.getInt(1), size.getInt(2)};
        for (int axis : result) { if (axis < 1 || axis > 48) { throw new IllegalArgumentException("sparse dimensions outside 1..48"); } }
        return result;
    }
    private static void validateState(CompoundTag state) {
        if (!state.contains("Name", Tag.TAG_STRING)) { throw new IllegalArgumentException("missing layer block name"); }
        String name = state.getString("Name");
        if (!name.startsWith("minecraft:") || name.contains("command_block") || name.contains("structure_block")
                || name.contains("jigsaw") || name.contains("spawner") || name.contains("portal")) {
            throw new IllegalArgumentException("unsupported layer block: " + name);
        }
        if (state.contains("Properties")) {
            if (!state.contains("Properties", Tag.TAG_COMPOUND)) { throw new IllegalArgumentException("invalid block properties"); }
            var properties = state.getCompound("Properties");
            for (String key : properties.getAllKeys()) { if (!(properties.get(key) instanceof StringTag)) { throw new IllegalArgumentException("block properties must be strings"); } }
        }
    }
    private LayeredRoomTemplate() {}
}
