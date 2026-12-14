/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/tools/AtomicUserDataWriteTool.java
Amac: Kullanici durum dosyalarini atomik yayinlamak
Modul - Java Tool
Version: 0.3.1
Aciklama: Same-directory staging, force ve fail-closed atomic replace
Bagimli Oldugu Katman: Tool
*/
package com.unizip.desktop.tools;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

public final class AtomicUserDataWriteTool {
    private AtomicUserDataWriteTool() {}

    public static void writeUtf8(Path destination, String content) throws IOException {
        Path target = Objects.requireNonNull(destination, "destination").toAbsolutePath().normalize();
        byte[] bytes = Objects.requireNonNull(content, "content").getBytes(StandardCharsets.UTF_8);
        Path parent = target.getParent();
        if (parent == null) throw new IOException("User data destination has no parent");
        Files.createDirectories(parent);
        if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("User data parent must be a regular directory");
        }
        requireOrdinaryTarget(target);
        Path staged = Files.createTempFile(parent, ".unizip-state-", ".part");
        try {
            try (FileChannel channel = FileChannel.open(staged, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            requireOrdinaryTarget(target);
            Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    private static void requireOrdinaryTarget(Path target) throws IOException {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("User data destination must be a regular file");
        }
    }
}
