package cn.saodg.api;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SaodgApiTest {
    @AfterEach
    void tearDown() {
        SaodgApi.reset();
    }

    @Test
    void defaultProviderFailsClosedForCombatAndAllowsLegacyKills() {
        SaodgApi.reset();
        assertFalse(SaodgApi.isManaged(null));
        assertNull(SaodgApi.runId(null));
        assertFalse(SaodgApi.sameInstance(null, null));
        assertFalse(SaodgApi.assetsFrozen(null));
        assertFalse(SaodgApi.isBoundMaterial(null));
        assertFalse(SaodgApi.mayUseBoundMaterial(null, null));
        assertTrue(SaodgApi.countsForLegacyKills(null));
        assertFalse(SaodgApi.canCast(null));
        assertFalse(SaodgApi.canHarm(null, null));
        assertFalse(SaodgApi.canSupport(null, null));
    }

    @Test
    void registeredProviderReceivesAllFacadeCalls() {
        UUID run = UUID.fromString("11111111-2222-3333-4444-555555555555");
        SaodgApiProvider stub = new SaodgApiProvider() {
            @Override public boolean isManaged(Entity entity) { return true; }
            @Override public UUID runId(Entity entity) { return run; }
            @Override public boolean assetsFrozen(Player player) { return true; }
            @Override public boolean isBoundMaterial(ItemStack item) { return true; }
            @Override public boolean mayUseBoundMaterial(ServerPlayer player, ItemStack item) { return true; }
            @Override public boolean countsForLegacyKills(Entity victim) { return false; }
            @Override public boolean canCast(Entity source) { return true; }
            @Override public boolean canHarm(Entity source, Entity target) { return true; }
            @Override public boolean canSupport(Entity source, Entity target) { return true; }
        };

        SaodgApi.register(stub);
        assertSame(stub, SaodgApi.provider());
        assertTrue(SaodgApi.isManaged(null));
        assertEquals(run, SaodgApi.runId(null));
        assertTrue(SaodgApi.sameInstance(null, null));
        assertTrue(SaodgApi.assetsFrozen(null));
        assertTrue(SaodgApi.isBoundMaterial(null));
        assertTrue(SaodgApi.mayUseBoundMaterial(null, null));
        assertFalse(SaodgApi.countsForLegacyKills(null));
        assertTrue(SaodgApi.canCast(null));
        assertTrue(SaodgApi.canHarm(null, null));
        assertTrue(SaodgApi.canSupport(null, null));

        SaodgApi.reset();
        assertNotSame(stub, SaodgApi.provider());
        assertFalse(SaodgApi.isManaged(null));
        assertTrue(SaodgApi.countsForLegacyKills(null));
    }

    @Test
    void registerRejectsNullProvider() {
        assertThrows(NullPointerException.class, () -> SaodgApi.register(null));
    }

    @Test
    void apiPackageHasNoReverseDependenciesOnInternalLayers() throws IOException {
        Path apiDir = Path.of("src/main/java/cn/saodg/api");
        assertTrue(Files.isDirectory(apiDir), "Expected cn.saodg.api source directory");
        List<String> forbidden = List.of(
                "cn.saodg.application.",
                "cn.saodg.platform.",
                "cn.saodg.integration.",
                "cn.saodg.bootstrap.",
                "cn.saodg.client."
        );
        try (var stream = Files.walk(apiDir)) {
            List<Path> files = stream.filter(path -> path.toString().endsWith(".java")).toList();
            assertFalse(files.isEmpty());
            for (Path file : files) {
                String content = Files.readString(file);
                for (String prefix : forbidden) {
                    assertFalse(content.contains(prefix),
                            () -> file + " must not depend on internal package prefix " + prefix);
                }
            }
        }
    }
}
