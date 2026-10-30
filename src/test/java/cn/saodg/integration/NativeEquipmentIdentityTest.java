package cn.saodg.integration;

import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativeEquipmentIdentityTest {
    @Test void legacyHostileArrowsRequireTheExactInertPayloadAndRegisteredMobOwner() throws Exception {
        var owner = java.util.UUID.randomUUID();
        var arrow = TagParser.parseTag("{pickup:0b,ForgeData:{\"attributeslib.arrow.done\":1b},ForgeCaps:{\"aether:phoenix_arrow\":{FireTime:0,PhoenixArrow:0b}}}");
        arrow.putUUID("Owner", owner); var trusted = java.util.Set.of(owner); var before = arrow.copy();
        assertTrue(NativeEncounterEntities.legacyArrowData(arrow, trusted)); assertEquals(before, arrow);
        assertFalse(NativeEncounterEntities.legacyArrowData(arrow, java.util.Set.of(java.util.UUID.randomUUID())));
        arrow.putByte("pickup", (byte) 1); assertFalse(NativeEncounterEntities.legacyArrowData(arrow, trusted)); arrow.putByte("pickup", (byte) 0);
        arrow.getCompound("ForgeCaps").getCompound("aether:phoenix_arrow").putByte("PhoenixArrow", (byte) 1);
        assertFalse(NativeEncounterEntities.legacyArrowData(arrow, trusted));
        arrow = before.copy(); arrow.getCompound("ForgeCaps").put("unknown:cargo", new CompoundTag());
        assertFalse(NativeEncounterEntities.legacyArrowData(arrow, trusted));
        arrow = before.copy(); arrow.put("item", new CompoundTag()); assertFalse(NativeEncounterEntities.legacyArrowData(arrow, trusted));
    }
    private static ListTag equipment(String main, String off) throws Exception {
        var result = new ListTag();
        for (String id : new String[]{main, off, "minecraft:air", "minecraft:air", "minecraft:air", "minecraft:air"}) {
            var item = new CompoundTag(); item.putString("id", id); item.putByte("Count", (byte) (id.equals("minecraft:air") ? 0 : 1));
            if (!id.equals("minecraft:air")) { var tag = new CompoundTag(); tag.putInt("Damage", 0); item.put("tag", tag); }
            result.add(item);
        }
        return result;
    }
    @Test void actualThreeLegacyBirthFingerprintsAcceptOnlyBareAirCountReloadChanges() throws Exception {
        String[] hashes = {"c06dcd674774179ba6f67f5b6ca0d754581cb9b41fe0b4ad6e1da6f5b526c965", "b52461abdc39ba07ad556ec1ce229e8e7ba20c11f4e405cdf37c8909f8ffa7e9", "448dd67764b8f70813075bca7af29ee59d6fe9f4d76aa4931a31dc5f6e30cb48"};
        var items = new ListTag[]{equipment("cataclysm:black_steel_axe", "minecraft:air"), equipment("cataclysm:black_steel_sword", "minecraft:air"), equipment("cataclysm:black_steel_axe", "cataclysm:black_steel_targe")};
        for (int i = 0; i < items.length; i++) { var before = items[i].copy(); assertTrue(NativeEncounterEntities.matchesSavedEquipment(items[i], hashes[i])); assertEquals(before, items[i]); }
    }
    @Test void changedRealGearOrUnknownEmptySlotDataIsStillRejected() throws Exception {
        String hash = "c06dcd674774179ba6f67f5b6ca0d754581cb9b41fe0b4ad6e1da6f5b526c965";
        var items = equipment("cataclysm:black_steel_axe", "minecraft:air");
        items.getCompound(0).getCompound("tag").putInt("Damage", 1); assertFalse(NativeEncounterEntities.matchesSavedEquipment(items, hash));
        items = equipment("minecraft:diamond_sword", "minecraft:air"); assertFalse(NativeEncounterEntities.matchesSavedEquipment(items, hash));
        items = equipment("cataclysm:black_steel_axe", "minecraft:diamond"); assertFalse(NativeEncounterEntities.matchesSavedEquipment(items, hash));
        items = equipment("cataclysm:black_steel_axe", "minecraft:air"); items.getCompound(1).put("ForgeCaps", new CompoundTag()); assertFalse(NativeEncounterEntities.matchesSavedEquipment(items, hash));
        assertFalse(NativeEncounterEntities.matchesSavedEquipment(items, ""));
    }
}
