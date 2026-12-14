/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/test/java/com/unizip/desktop/tools/UserDataFileLockToolTest.java
Amac: Gercek JVM processleri ile userdata lock kontratini dogrulamak
Modul - Java JUnit
Version: 0.3.1
Aciklama: Concurrent recent merge, history append, invalid lock ve timeout
Bagimli Oldugu Katman: Test | Tool | Repo
*/
package com.unizip.desktop.tools;

import com.unizip.desktop.repositories.RecentArchiveRepository;
import com.unizip.desktop.repositories.HistoryRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

final class UserDataFileLockToolTest {
    @TempDir Path temp;

    @Test
    void independentJvmWritersPreserveAllEightRecentEntriesAndHistoryLines() throws Exception {
        String executable = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT)
                .contains("windows") ? "java.exe" : "java";
        Path java = Path.of(System.getProperty("java.home"), "bin", executable);
        String cp = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Process a = null;
        Process b = null;
        try {
            a = new ProcessBuilder(java.toString(), "-cp", cp, Writer.class.getName(), temp.toString(), "a")
                    .redirectErrorStream(true).redirectOutput(temp.resolve("a.out").toFile()).start();
            b = new ProcessBuilder(java.toString(), "-cp", cp, Writer.class.getName(), temp.toString(), "b")
                    .redirectErrorStream(true).redirectOutput(temp.resolve("b.out").toFile()).start();
            Files.createFile(temp.resolve("start"));
            assertTrue(a.waitFor(30, TimeUnit.SECONDS));
            assertTrue(b.waitFor(30, TimeUnit.SECONDS));
            assertEquals(0, a.exitValue(), Files.readString(temp.resolve("a.out")));
            assertEquals(0, b.exitValue(), Files.readString(temp.resolve("b.out")));
            Set<Path> expected = new HashSet<>();
            Set<String> expectedLines = new HashSet<>();
            for (String prefix : List.of("a", "b")) {
                for (int i = 0; i < 4; i++) {
                    expected.add(temp.resolve(prefix + i + ".zip"));
                    expectedLines.add(prefix + i);
                }
            }
            assertEquals(expected, new HashSet<>(new RecentArchiveRepository(temp).readRecentArchives()));
            List<String> lines = new HistoryRepository(temp).readAll();
            assertEquals(8, lines.size());
            assertEquals(expectedLines, new HashSet<>(lines));
        } finally {
            for (Process process : new Process[]{a, b}) {
                if (process != null && process.isAlive()) {
                    process.destroyForcibly();
                    process.waitFor(5, TimeUnit.SECONDS);
                }
            }
        }
    }

    @Test
    void invalidLockPathDoesNotReplaceExistingRecentState() throws Exception {
        Path state = Files.writeString(temp.resolve("recent-archives.yml"), "original");
        Files.createDirectory(temp.resolve("recent-archives.yml.lock"));
        assertThrows(IOException.class, () -> new RecentArchiveRepository(temp).addRecentArchive(temp.resolve("new.zip")));
        assertEquals("original", Files.readString(state));
    }

    @Test
    void contentionTimesOutWithoutExecutingMutationAndLockIsReusable() throws Exception {
        Path state = temp.resolve("state.yml");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var holder = executor.submit(() -> {
                UserDataFileLockTool.runLocked(state, () -> {
                    entered.countDown();
                    try {
                        if (!release.await(10, TimeUnit.SECONDS)) throw new IOException("Test release timed out");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IOException(e);
                    }
                });
                return null;
            });
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                assertThrows(IOException.class, () -> UserDataFileLockTool.runLocked(state,
                        () -> Files.writeString(state, "unexpected")));
                assertFalse(Files.exists(state));
            } finally {
                release.countDown();
            }
            holder.get(5, TimeUnit.SECONDS);
        }
        UserDataFileLockTool.runLocked(state, () -> Files.writeString(state, "released"));
        assertEquals("released", Files.readString(state));
    }

    public static final class Writer {
        public static void main(String[] args) throws Exception {
            Path root = Path.of(args[0]);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!Files.exists(root.resolve("start"))) {
                if (System.nanoTime() >= deadline) throw new IOException("Start gate timed out");
                Thread.sleep(10);
            }
            for (int i = 0; i < 4; i++) {
                new RecentArchiveRepository(root).addRecentArchive(root.resolve(args[1] + i + ".zip"));
                new HistoryRepository(root).append(args[1] + i);
            }
        }
    }
}
