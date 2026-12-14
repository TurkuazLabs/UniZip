/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/tools/UserDataFileLockTool.java
Amac: Ortak userdata mutasyonlarini processler arasi serilestirmek
Modul - Java Tool
Version: 0.3.1
Aciklama: Stable sidecar, bounded OS lock, same JVM guard, no unsafe fallback
Bagimli Oldugu Katman: Tool
*/
package com.unizip.desktop.tools;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

public final class UserDataFileLockTool {
    private static final long TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(3);
    private static final long POLL_MILLIS = 25;
    // Avoid opening/closing competing descriptors for the same POSIX lock in this JVM.
    private static final ReentrantLock JVM_GUARD = new ReentrantLock();

    private UserDataFileLockTool() {}

    @FunctionalInterface
    public interface IoAction {
        void run() throws IOException;
    }

    public static void runLocked(Path stateFile, IoAction action) throws IOException {
        if (JVM_GUARD.isHeldByCurrentThread()) {
            throw new IOException("Nested user data locks are not supported");
        }
        long start = System.nanoTime();
        try {
            if (!JVM_GUARD.tryLock(TIMEOUT_NANOS, TimeUnit.NANOSECONDS)) {
                throw new IOException("User data lock timed out");
            }
            try {
                Path target = stateFile.toAbsolutePath().normalize();
                Path parent = target.getParent();
                if (parent == null) throw new IOException("User data file has no parent");
                Files.createDirectories(parent);
                if (!Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("User data parent is not an ordinary directory");
                }
                Path lockPath = parent.resolve(target.getFileName() + ".lock");
                if (Files.exists(lockPath, LinkOption.NOFOLLOW_LINKS)
                        && !Files.isRegularFile(lockPath, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("User data lock is not an ordinary file");
                }
                // Never delete a lock file: another process may already have it open.
                try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE,
                        StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                    while (System.nanoTime() - start < TIMEOUT_NANOS) {
                        try (FileLock lock = channel.tryLock()) {
                            if (lock != null) {
                                action.run();
                                return;
                            }
                        }
                        Thread.sleep(POLL_MILLIS);
                    }
                    throw new IOException("User data lock timed out");
                }
            } finally {
                JVM_GUARD.unlock();
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            InterruptedIOException failure = new InterruptedIOException("User data lock interrupted");
            failure.initCause(exception);
            throw failure;
        }
    }
}
