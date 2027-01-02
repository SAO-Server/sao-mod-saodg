package cn.saodg.infrastructure.persistence;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.zip.GZIPInputStream;

/** Explicit critical-state barrier: force, atomic replace, then disk read-back. */
public final class AtomicNbtStore {
    private final Path path;
    private final long compressedLimit;

    public AtomicNbtStore(Path path) { this(path, 32L * 1024 * 1024); }

    AtomicNbtStore(Path path, long compressedLimit) {
        this.path = path;
        this.compressedLimit = compressedLimit;
    }

    boolean isPresent() { return Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS); }

    public CompoundTag load() throws IOException {
        if (!Files.exists(path)) { return null; }
        return read(path);
    }

    public void save(CompoundTag state) throws IOException {
        Files.createDirectories(path.getParent());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(state, bytes);
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes.toByteArray());
            while (buffer.hasRemaining()) { channel.write(buffer); }
            channel.force(true);
        }
        if (!state.equals(read(temporary))) { throw new IOException("temporary read-back mismatch"); }
        // Fail closed on filesystems that do not support atomic replacement.
        Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        if (!state.equals(load())) { throw new IOException("journal read-back mismatch"); }
    }

    private CompoundTag read(Path file) throws IOException {
        if (Files.size(file) > compressedLimit) { throw new IOException("journal exceeds size limit"); }
        return decode(Files.readAllBytes(file));
    }

    public static CompoundTag decode(byte[] compressed) throws IOException {
        try (DataInputStream input = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(compressed)))) {
            return NbtIo.read(input, new NbtAccounter(64L * 1024 * 1024));
        }
    }
}
