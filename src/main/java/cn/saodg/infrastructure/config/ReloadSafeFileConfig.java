package cn.saodg.infrastructure.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.utils.CommentedConfigWrapper;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;

/** The pinned NightConfig 3.6.4 loader locks WriteSyncFileConfig, but autosave.set mutates before that lock. */
public final class ReloadSafeFileConfig extends CommentedConfigWrapper<CommentedConfig> implements CommentedFileConfig {
    private final CommentedFileConfig file;
    private final Object loadLock;

    private ReloadSafeFileConfig(CommentedFileConfig file) {
        super(file);
        this.file = file;
        this.loadLock = loadLock(file);
    }

    public static CommentedConfig wrap(CommentedConfig config) {
        if (config instanceof ReloadSafeFileConfig || !(config instanceof CommentedFileConfig file)) { return config; }
        return new ReloadSafeFileConfig(file);
    }

    /** Deliberately isolated implementation dependency for the project's pinned loader/library baseline. */
    static Object loadLock(Object wrapper) {
        var seen = new IdentityHashMap<Object, Boolean>();
        for (int depth = 0; wrapper != null && depth < 8 && seen.put(wrapper, true) == null; depth++) {
            var type = wrapper.getClass();
            if (type.getName().equals("com.electronwill.nightconfig.core.file.WriteSyncFileConfig")) { return wrapper; }
            if (!type.getName().startsWith("com.electronwill.nightconfig.core.")) { break; }
            Field field = field(type, "fileConfig");
            if (field == null) { field = field(type, "config"); }
            if (field == null) { break; }
            try {
                field.setAccessible(true);
                wrapper = field.get(wrapper);
            } catch (ReflectiveOperationException | RuntimeException error) {
                throw new IllegalStateException("Cannot acquire pinned NightConfig reload lock", error);
            }
        }
        throw new IllegalStateException("Unsupported NightConfig file wrapper; synchronous reload lock is required");
    }

    private static Field field(Class<?> type, String name) {
        for (Class<?> parent = type; parent != null; parent = parent.getSuperclass()) {
            try { return parent.getDeclaredField(name); }
            catch (NoSuchFieldException absent) { /* Continue through the known wrapper hierarchy. */ }
        }
        return null;
    }

    @Override public <T> T getRaw(List<String> path) {
        synchronized (loadLock) { return super.getRaw(path); }
    }
    @Override public <T> T set(List<String> path, Object value) {
        synchronized (loadLock) { return super.set(path, value); }
    }
    @Override public boolean add(List<String> path, Object value) {
        synchronized (loadLock) { return super.add(path, value); }
    }
    @Override public <T> T remove(List<String> path) {
        synchronized (loadLock) { return super.remove(path); }
    }
    @Override public void clear() { synchronized (loadLock) { super.clear(); } }
    @Override public String setComment(List<String> path, String comment) {
        synchronized (loadLock) { return super.setComment(path, comment); }
    }
    @Override public String removeComment(List<String> path) {
        synchronized (loadLock) { return super.removeComment(path); }
    }
    @Override public File getFile() { return file.getFile(); }
    @Override public Path getNioPath() { return file.getNioPath(); }
    @Override public void save() { synchronized (loadLock) { file.save(); } }
    @Override public void load() { synchronized (loadLock) { file.load(); } }
    @Override public void close() { synchronized (loadLock) { file.close(); } }
}
