package cn.saodg.integration.kubejs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.FileVisitResult;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;

/** Additional read-only evidence for an explicitly declared old wallet-only pack, never a market recovery fallback. */
final class LegacyWalletAssetScope {
    private static final Set<String> MARKET_SCRIPTS = Set.of("sao_ui_data.js", "sao_auction.js", "sao_bazaar.js",
            "sao_commerce.js", "sao_trade.js", "sao_ui_money.js", "sao_market.js");

    static boolean available(Path root) {
        try {
            root = root.toAbsolutePath().normalize();
            if (!root.toRealPath().equals(root) || !directory(root)) { return false; }
            Path kubejs = root.resolve("kubejs");
            if (!directory(kubejs)) { return false; }
            Path scripts = kubejs.resolve("server_scripts");
            if (!directory(scripts)) { return false; }
            boolean[] marketCode = {false};
            Files.walkFileTree(scripts, new SimpleFileVisitor<>() {
                @Override public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                    if (MARKET_SCRIPTS.contains(directory.getFileName().toString().toLowerCase(java.util.Locale.ROOT))) {
                        marketCode[0] = true; return FileVisitResult.TERMINATE;
                    }
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    if (attributes.isSymbolicLink() || attributes.isOther()
                            || MARKET_SCRIPTS.contains(file.getFileName().toString().toLowerCase(java.util.Locale.ROOT))) {
                        marketCode[0] = true; return FileVisitResult.TERMINATE;
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
            if (marketCode[0]) { return false; }
            Path data = kubejs.resolve("data"); var attributes = attributes(data);
            if (attributes == null) { return true; }
            if (!directory(data)) { return false; }
            try (var files = Files.newDirectoryStream(data)) {
                for (Path file : files) {
                    // Retain orphan temporaries, backups and malformed entries as owner evidence too.
                    if (file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).startsWith("sao_market")) { return false; }
                }
            }
            return true;
        } catch (IOException | RuntimeException error) {
            cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG legacy wallet asset scope check failed; treating external market as present", error);
            return false;
        }
    }

    private static BasicFileAttributes attributes(Path path) throws IOException {
        try { return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); }
        catch (NoSuchFileException absent) { return null; }
    }
    private static boolean directory(Path path) throws IOException {
        var attributes = attributes(path);
        return attributes != null && attributes.isDirectory() && !attributes.isSymbolicLink() && !attributes.isOther();
    }
    private LegacyWalletAssetScope() {}
}
