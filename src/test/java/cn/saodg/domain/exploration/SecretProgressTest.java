package cn.saodg.domain.exploration;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SecretProgressTest {
    @Test void inscriptionRequiresAnActualMemberReadAndCreditsOnlyAfterDiscovery() {
        UUID reader = UUID.randomUUID(), finder = UUID.randomUUID(), late = UUID.randomUUID(), outsider = UUID.randomUUID();
        var secret = new SecretProgress(SecretProgress.Kind.INSCRIPTION, Set.of(reader, finder, late));
        assertEquals(SecretProgress.Result.NEED_CLUE, secret.claim(finder)); assertTrue(secret.contributors().isEmpty());
        assertFalse(secret.read(outsider)); assertFalse(secret.ready());
        assertTrue(secret.read(reader)); assertFalse(secret.read(reader)); assertTrue(secret.contributors().isEmpty());
        assertFalse(secret.read(late)); // Already decoded: redundant reading cannot mint another mechanic assist.
        assertEquals(SecretProgress.Result.REJECTED, secret.claim(outsider));
        assertEquals(SecretProgress.Result.FOUND, secret.claim(finder)); assertEquals(Set.of(reader, finder), secret.contributors());
        assertEquals(SecretProgress.Result.ALREADY_FOUND, secret.claim(reader)); assertFalse(secret.read(finder));
        assertThrows(UnsupportedOperationException.class, () -> secret.contributors().clear());
    }
    @Test void anOptionalCacheHintCannotMintAnAssistAndIndependentInstancesDoNotShareClues() {
        UUID reader = UUID.randomUUID(), finder = UUID.randomUUID(); var members = Set.of(reader, finder);
        var cache = new SecretProgress(SecretProgress.Kind.CACHE, members); cache.read(reader);
        assertEquals(SecretProgress.Result.FOUND, cache.claim(finder)); assertEquals(Set.of(finder), cache.contributors());
        var first = new SecretProgress(SecretProgress.Kind.INSCRIPTION, members); var second = new SecretProgress(SecretProgress.Kind.INSCRIPTION, members);
        first.read(reader); assertEquals(SecretProgress.Result.NEED_CLUE, second.claim(finder));
        assertEquals(SecretProgress.Result.FOUND, first.claim(finder));
    }
    @Test void membershipIsFrozenAndUnknownActorsCannotChangeState() {
        UUID actor = UUID.randomUUID(); var original = new HashSet<>(Set.of(actor));
        var secret = new SecretProgress(SecretProgress.Kind.INSCRIPTION, original); original.clear();
        assertFalse(secret.read(null)); assertEquals(SecretProgress.Result.REJECTED, secret.claim(null));
        assertTrue(secret.read(actor)); assertEquals(SecretProgress.Result.FOUND, secret.claim(actor));
        assertEquals(Set.of(actor), secret.contributors());
        assertThrows(IllegalArgumentException.class, () -> new SecretProgress(SecretProgress.Kind.CACHE, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new SecretProgress(SecretProgress.Kind.CACHE, Set.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())));
    }
}
