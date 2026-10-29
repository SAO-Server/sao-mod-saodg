package cn.saodg.integration.kubejs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LegacyWalletAssetScopeTest {
    @TempDir Path root;

    private Path scripts() throws Exception { return Files.createDirectories(root.resolve("kubejs/server_scripts")); }

    @Test void missingOrMalformedPackDirectoriesCannotProveWalletOnly() throws Exception {
        assertFalse(LegacyWalletAssetScope.available(root));
        Files.writeString(root.resolve("kubejs"), "not a directory");
        assertFalse(LegacyWalletAssetScope.available(root)); Files.delete(root.resolve("kubejs"));
        scripts(); assertTrue(LegacyWalletAssetScope.available(root));
        Files.writeString(root.resolve("kubejs/data"), "unreadable as a directory");
        assertFalse(LegacyWalletAssetScope.available(root));
    }

    @Test void knownMarketScriptsBlockEvenWhenEmptyOrUnloaded() throws Exception {
        Path scripts = scripts();
        for (String name : new String[] {"sao_ui_data.js", "sao_auction.js", "sao_bazaar.js", "sao_commerce.js", "sao_trade.js", "sao_ui_money.js", "sao_market.js"}) {
            Path file = scripts.resolve(name); Files.writeString(file, "");
            assertFalse(LegacyWalletAssetScope.available(root), name); Files.delete(file);
        }
        assertTrue(LegacyWalletAssetScope.available(root));
        Path nested = Files.createDirectories(scripts.resolve("economy/nested"));
        Files.writeString(nested.resolve("SAO_UI_DATA.js"), "");
        assertFalse(LegacyWalletAssetScope.available(root), "KubeJS also loads scripts in nested directories");
    }

    @Test void retainedMarketStoresTemporariesAndDirectoriesCannotBecomeClear() throws Exception {
        scripts(); Path data = Files.createDirectories(root.resolve("kubejs/data"));
        Files.writeString(data.resolve("unrelated.json"), "{}"); assertTrue(LegacyWalletAssetScope.available(root));
        for (String name : new String[] {"sao_market_store.json", "sao_market_recovery.json", "sao_market_store.json.tmp", "SAO_MARKET_previous.bak"}) {
            Path file = data.resolve(name); Files.writeString(file, "corrupt");
            assertFalse(LegacyWalletAssetScope.available(root), name); Files.delete(file);
        }
        Files.createDirectory(data.resolve("sao_market_unknown")); assertFalse(LegacyWalletAssetScope.available(root));
    }
}
