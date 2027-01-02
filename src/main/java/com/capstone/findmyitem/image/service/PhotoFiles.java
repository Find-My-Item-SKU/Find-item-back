package com.capstone.findmyitem.image.service;

import static com.capstone.findmyitem.common.error.ErrorCode.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

import com.capstone.findmyitem.common.error.BusinessException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.FileSystemUtils;

/** Relative storage keys are scoped to a specific item or return request. */
final class PhotoFiles {
    private static final Pattern FILE = Pattern.compile("[a-f0-9]{32}[.](jpg|png|webp)");
    private static final Pattern LEGACY = Pattern.compile("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}[.]jpg");
    private static final int MAX_BYTES = 10 * 1024 * 1024;
    private final Path root;
    private final boolean legacyH2;
    private final boolean temporary;

    PhotoFiles(String directory, boolean legacyH2, boolean temporary) throws IOException {
        this.legacyH2 = legacyH2;
        this.temporary = temporary;
        root = temporary ? Files.createTempDirectory("find-item-preview-")
                : Path.of(directory).toAbsolutePath().normalize();
    }

    void cleanupPreview() throws IOException {
        if (temporary) FileSystemUtils.deleteRecursively(root);
    }

    static String publicItem(long item) { return "public/items/" + item + "/"; }
    static String privateItem(long member, long item) { return "private/members/" + member + "/items/" + item + "/"; }
    static String evidence(long member, long request) { return "private/members/" + member + "/evidence/" + request + "/"; }

    boolean accepts(String scope, String key) {
        return key != null && ((key.startsWith(scope) && FILE.matcher(key.substring(scope.length())).matches())
                || (legacyH2 && LEGACY.matcher(key).matches()));
    }

    private Path path(String scope, String key) {
        if (!accepts(scope, key)) throw new BusinessException(IMAGE_ACCESS_DENIED);
        Path file = root.resolve(key).normalize();
        checkDirectories(file);
        return file;
    }

    private void checkDirectories(Path file) {
        if (!file.startsWith(root)) throw new BusinessException(IMAGE_ACCESS_DENIED);
        for (Path dir = file.getParent(); dir != null && dir.startsWith(root); dir = dir.getParent()) {
            if (Files.isSymbolicLink(dir)) throw new BusinessException(IMAGE_ACCESS_DENIED);
        }
    }

    private static Path thumbnail(Path file) {
        return file.resolveSibling(file.getFileName() + ".thumb.jpg");
    }

    private static byte[] bytes(Path file) {
        if (Files.isSymbolicLink(file)) throw new BusinessException(IMAGE_ACCESS_DENIED);
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) throw new BusinessException(ITEM_NOT_FOUND);
        try (var input = Files.newInputStream(file, NOFOLLOW_LINKS)) {
            byte[] data = input.readNBytes(MAX_BYTES + 1);
            if (data.length > MAX_BYTES) throw new BusinessException(IMAGE_TOO_LARGE);
            return data;
        } catch (IOException ex) {
            throw new BusinessException(ITEM_NOT_FOUND);
        }
    }

    byte[] read(String scope, String key, boolean small) {
        Path file = path(scope, key);
        return bytes(small && Files.exists(thumbnail(file), NOFOLLOW_LINKS) ? thumbnail(file) : file);
    }

    String save(String scope, byte[] original, byte[] preview) {
        return create(scope, ".jpg", original, preview);
    }

    // Copy first: a rollback must leave the previously visible file and its preview intact.
    String reclassify(String oldScope, String oldKey, String newScope) {
        Path old = path(oldScope, oldKey);
        Path preview = thumbnail(old);
        String next = create(newScope, oldKey.substring(oldKey.lastIndexOf('.')), bytes(old),
                Files.exists(preview, NOFOLLOW_LINKS) ? bytes(preview) : null);
        removeOnCommit(oldScope, oldKey);
        return next;
    }

    void removeOnCommit(String scope, String key) {
        Path file = path(scope, key);
        removeAfter(file, TransactionSynchronization.STATUS_COMMITTED);
        removeAfter(thumbnail(file), TransactionSynchronization.STATUS_COMMITTED);
    }

    private synchronized String create(String scope, String extension, byte[] original, byte[] preview) {
        if (!TransactionSynchronizationManager.isSynchronizationActive())
            throw new IllegalStateException("An upload requires a transaction");
        String key = scope + UUID.randomUUID().toString().replace("-", "") + extension;
        Path file = path(scope, key);
        try {
            Files.createDirectories(file.getParent());
            checkDirectories(file);
            write(file, original);
            if (preview != null) write(thumbnail(file), preview);
            return key;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private void write(Path file, byte[] data) throws IOException {
        try (var output = Files.newOutputStream(file, CREATE_NEW, NOFOLLOW_LINKS)) {
            removeAfter(file, TransactionSynchronization.STATUS_ROLLED_BACK);
            output.write(data);
        }
    }

    private void removeAfter(Path file, int status) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int result) {
                if (result == status) remove(file);
            }
        });
    }

    private synchronized void remove(Path file) {
        try {
            checkDirectories(file);
            Files.deleteIfExists(file);
            for (Path dir = file.getParent(); !dir.equals(root); dir = dir.getParent()) {
                try { Files.deleteIfExists(dir); }
                catch (DirectoryNotEmptyException inUse) { break; }
            }
        } catch (IOException | BusinessException ex) {
            LoggerFactory.getLogger(PhotoFiles.class).warn("Failed to clean up an unreferenced upload");
        }
    }
}
