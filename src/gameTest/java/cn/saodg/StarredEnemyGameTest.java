package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.infrastructure.persistence.RunRecord;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class StarredEnemyGameTest {
    @GameTest(template = "empty")
    public static void fixedDefinitionsAndRequiredFlagsPreserveOrdinaryVersusStarredIdentity(GameTestHelper helper) throws Exception {
        var snapshot = InstanceService.require(helper.getLevel().getServer()).content();
        for (var room : snapshot.rooms().values()) {
            if (room.encounter().isEmpty()) { continue; }
            var waves = snapshot.encounters().get(room.encounter()).waves();
            boolean multiRound = room.kind() == Layout.Kind.ELITE || room.kind() == Layout.Kind.OUTPOST;
            helper.assertTrue(multiRound ? waves.size() > 1 : waves.size() == 1, "Elite and blood rooms have multiple rounds; ordinary rooms have one fixed batch");
            helper.assertTrue(waves.get(0).prepareTicks() == 0 && waves.get(0).starredCount() < waves.get(0).count(), "Initial fixed roster contains both starred and ordinary enemies");
        }
        var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(88413, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(UUID.randomUUID()), layout, snapshot, definition, "trial"); record.vanillaEnemies = true;
        var normal = new RunRecord.ManagedEntity(UUID.randomUUID(), UUID.randomUUID(), 1, "minecraft:zombie", false, false);
        record.managed.put(normal.id(), normal); var encoded = record.save();
        helper.assertTrue(!RunRecord.load(encoded).managed.get(normal.id()).required(), "A normal enemy must remain optional after journal readback");
        var legacy = encoded.copy(); legacy.getList("managed_entities", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).remove("required");
        helper.assertTrue(RunRecord.load(legacy).managed.get(normal.id()).required(), "Missing old metadata means old required behavior, never guessed optional credit");
        var invalid = encoded.copy(); invalid.getList("managed_entities", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).putByte("required", (byte) 2);
        boolean rejected = false; try { RunRecord.load(invalid); } catch (IOException expected) { rejected = true; }
        helper.assertTrue(rejected, "Invalid required flag must be preserved and rejected"); helper.succeed();
    }
}
