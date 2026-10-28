package cn.saodg.integration.kubejs;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalAssetHistoryTest {
    private CompoundTag receipt() {
        var root = new CompoundTag(); var persisted = new CompoundTag();
        persisted.putString("sao_market_receipt_v2", "owner-defined"); root.put("PlayerPersisted", persisted); return root;
    }
    @Test void bothOwnerNamespacesRequireTheFenceWithoutMovingOrInterpretingReceipts() {
        for (String key : new String[] {"ForgeData", "KubeJSPersistentData"}) {
            var file = new CompoundTag(); file.put(key, receipt()); var before = file.copy();
            assertTrue(ExternalAssetHistory.fromFile(file)); assertEquals(before, file);
        }
        assertFalse(ExternalAssetHistory.fromFile(null)); assertFalse(ExternalAssetHistory.fromFile(new CompoundTag()));
        var ordinary = new CompoundTag(); ordinary.put("PlayerPersisted", new CompoundTag());
        assertFalse(ExternalAssetHistory.hasReceipt(ordinary));
    }
    @Test void malformedOwnerNamespacesCannotBecomeEvidenceOfNoOwner() {
        for (String key : new String[] {"ForgeData", "KubeJSPersistentData"}) {
            var file = new CompoundTag(); file.putString(key, "corrupt"); assertTrue(ExternalAssetHistory.fromFile(file));
            var root = new CompoundTag(); root.putInt("PlayerPersisted", 1); file.put(key, root); assertTrue(ExternalAssetHistory.fromFile(file));
        }
        var root = new CompoundTag(); var persisted = new CompoundTag(); persisted.putInt("sao_market_receipt_v2", 0);
        root.put("PlayerPersisted", persisted); assertTrue(ExternalAssetHistory.hasReceipt(root));
    }
}
