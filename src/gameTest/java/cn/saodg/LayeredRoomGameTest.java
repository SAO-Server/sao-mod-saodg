package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.infrastructure.content.LayeredRoomTemplate;
import cn.saodg.platform.forge.SaodgConfig;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("saodg_layers")
@PrefixGameTestTemplate(false)
public final class LayeredRoomGameTest {
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void refinedLayersLoadAndArePreferredWithoutRemovingFallbacks(GameTestHelper helper) {
        var content = InstanceService.require(helper.getLevel().getServer()).content();
        var finalized = content.rooms().values().stream().filter(room -> room.id().startsWith("saodg:finalized/")).toList();
        helper.assertTrue(finalized.size() == 58 && finalized.stream().mapToInt(room -> room.parts().size()).sum() == 104,
                "All fifty-eight finalized layered rooms and 104 composed parts must load");
        helper.assertTrue(content.rooms().values().stream().anyMatch(room -> room.template().priority() == 0),
                "Fallback rooms must remain loaded alongside preferred layered rooms");
        for (var room : finalized) {
            helper.assertTrue(room.template().priority() == 100 && room.rotations().equals(java.util.List.of(0, 1, 2, 3)),
                    "Finalized layered rooms declare all four rotations with explicit selection priority");
            for (var part : room.parts()) {
                var nbt = part.nbt(); var size = nbt.getList("size", Tag.TAG_INT);
                helper.assertTrue(nbt.getList("blocks", Tag.TAG_COMPOUND).size() == size.getInt(0) * size.getInt(1) * size.getInt(2),
                        "Runtime snapshot contains explicit air and full volume");
            }
        }
        var dungeon = content.dungeons().get("saodg:ruins_01"); int selected = 0;
        for (long seed = 0; seed < 32; seed++) {
            var layout = new LayoutGenerator().generate(seed, content.hash(), dungeon.sequences().get("trial"), content.pool(dungeon));
            int count = (int) layout.rooms().stream().filter(room -> content.rooms().get(room.definitionId()).template().priority() > 0).count();
            helper.assertTrue(count > 0, "Sample seed " + seed + " must use a compatible preferred authored room"); selected += count;
        }
        helper.assertTrue(selected >= 32, "Preferred authored rooms must actually appear across the sample layouts");
        helper.assertTrue(!SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get(), "Custom enemy attacks/particle telegraphs are temporarily disabled by default");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void sparseLayersComposeWithoutErasingOrMutatingSources(GameTestHelper helper) {
        var body = sparse(0, "minecraft:stone_bricks"); var wall = sparse(1, "minecraft:stone_brick_slab");
        wall.getList("palette", Tag.TAG_COMPOUND).getCompound(0).put("Properties", new CompoundTag());
        wall.getList("palette", Tag.TAG_COMPOUND).getCompound(0).getCompound("Properties").putString("type", "bottom");
        var originalBody = body.copy(); var originalWall = wall.copy(); var result = LayeredRoomTemplate.compose(body, wall);
        helper.assertTrue(result.getList("blocks", Tag.TAG_COMPOUND).size() == 32 && body.equals(originalBody) && wall.equals(originalWall), "Composition fills only the runtime volume and preserves both sparse sources");
        helper.assertTrue(result.getList("palette", Tag.TAG_COMPOUND).stream().anyMatch(tag -> ((CompoundTag) tag).getCompound("Properties").getString("type").equals("bottom")), "Block properties must survive palette merging");
        reject(helper, body, sparse(0, "minecraft:stone_bricks"));
        reject(helper, body, sparse(1, "minecraft:air"));
        reject(helper, body, sparse(1, "minecraft:command_block"));
        var mismatched = sparse(1, "minecraft:stone_bricks"); mismatched.getList("size", Tag.TAG_INT).set(1, IntTag.valueOf(9)); reject(helper, body, mismatched);
        var blockEntity = sparse(1, "minecraft:stone_bricks"); blockEntity.getList("blocks", Tag.TAG_COMPOUND).getCompound(0).put("nbt", new CompoundTag()); reject(helper, body, blockEntity);
        helper.succeed();
    }
    private static CompoundTag sparse(int x, String name) {
        var tag = new CompoundTag(); tag.putInt("DataVersion", 3465); var size = new ListTag();
        for (int axis : new int[]{2, 8, 2}) { size.add(IntTag.valueOf(axis)); } tag.put("size", size); tag.put("entities", new ListTag());
        var palette = new ListTag(); var state = new CompoundTag(); state.putString("Name", name); palette.add(state); tag.put("palette", palette);
        var blocks = new ListTag(); var block = new CompoundTag(); var pos = new ListTag();
        for (int axis : new int[]{x, 0, 0}) { pos.add(IntTag.valueOf(axis)); } block.put("pos", pos); block.putInt("state", 0); blocks.add(block); tag.put("blocks", blocks); return tag;
    }
    private static void reject(GameTestHelper helper, CompoundTag body, CompoundTag wall) {
        boolean rejected = false; try { LayeredRoomTemplate.compose(body, wall); } catch (IllegalArgumentException expected) { rejected = true; }
        helper.assertTrue(rejected, "Unsafe/mismatched/overlapping sparse layers must be rejected");
    }
}
