package cn.saodg.infrastructure;

import cn.saodg.application.InstanceMessages;
import cn.saodg.integration.sao.SaoAbilityItems;
import cn.saodg.integration.sao.SaoEpicHooks;
import cn.saodg.integration.sao.SaoPetAssetHooks;
import cn.saodg.integration.sao.SaoProfessionAreaHooks;
import cn.saodg.integration.sao.SaoRescueHooks;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.ProjectileDebits;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

class WeakHashMapConcurrencyAuditTest {
    private static final Pattern WEAK_HASH_MAP_CTOR = Pattern.compile("new\\s+(?:java\\.util\\.)?WeakHashMap\\s*<");
    private static final Pattern SYNC_WRAPPER = Pattern.compile("(?:java\\.util\\.)?Collections\\.synchronizedMap\\s*\\(\\s*new\\s+(?:java\\.util\\.)?WeakHashMap\\s*<");

    @Test
    void everyProductionWeakHashMapIsSynchronized() throws IOException {
        Path root = Path.of("src/main/java");
        assertTrue(Files.isDirectory(root), "Expected src/main/java directory");
        List<String> violations = new ArrayList<>();
        try (var files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
                String source = Files.readString(file, StandardCharsets.UTF_8);
                Matcher matcher = WEAK_HASH_MAP_CTOR.matcher(source);
                while (matcher.find()) {
                    int windowStart = Math.max(0, matcher.start() - 64);
                    String snippet = source.substring(windowStart, Math.min(source.length(), matcher.end() + 16));
                    if (!SYNC_WRAPPER.matcher(snippet).find()) {
                        int line = source.substring(0, matcher.start()).split("\n", -1).length;
                        violations.add(root.relativize(file) + ":" + line);
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), "Unsynchronized WeakHashMap instances found: " + violations);
    }

    @Test
    void serverStoppedCleanupHandlesNullSafely() {
        // Verify server-keyed caches expose and safely execute stopped() cleanup without NPEs.
        InstanceMessages.stopped(null);
        AssetGuard.stopped(null);
        ProjectileDebits.stopped(null);
        SaoAbilityItems.stopped(null);
        SaoRescueHooks.stopped(null);
        SaoPetAssetHooks.stopped(null);
        SaoEpicHooks.stopped(null);
        SaoProfessionAreaHooks.stopped(null);
    }
}
