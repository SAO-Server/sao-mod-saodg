package cn.saodg.integration.kubejs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LegacyWalletAssetScopeTest {
    @TempDir Path root;

    @BeforeEach void useCanonicalFixtureRoot() throws Exception {
        // Windows TEMP may use a DOS 8.3 alias (DOCUME~1). Production deliberately
        // requires a canonical trusted root; positive fixtures must meet that contract.
        root = root.toRealPath();
    }

    @Test void lexicalParentSegmentsAreNormalizedWithinTheCanonicalRoot() throws Exception {
        scripts();
        var alias = root.resolve("kubejs").resolve("..");
        assertTrue(LegacyWalletAssetScope.available(alias));
    }

    @Test void providerAliasesCannotBecomePositiveAssetScopeEvidence() throws Exception {
        var temporary = Files.createTempDirectory("saodg-wallet-alias-");
        try {
            Files.createDirectories(temporary.resolve("kubejs/server_scripts"));
            org.junit.jupiter.api.Assumptions.assumeFalse(temporary.toAbsolutePath().normalize().equals(temporary.toRealPath()), "provider has no short-name alias");
            assertFalse(LegacyWalletAssetScope.available(temporary));
            assertTrue(LegacyWalletAssetScope.available(temporary.toRealPath()));
        } finally {
            Files.deleteIfExists(temporary.resolve("kubejs/server_scripts"));
            Files.deleteIfExists(temporary.resolve("kubejs")); Files.deleteIfExists(temporary);
        }
    }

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
