/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/repositories/HistoryRepository.java
Amac: HistoryRepository kullanici durumunu saklamak
Modul - Java
Version: 0.3.1
Aciklama: Explicit ortak userdata dizini; eski constructor uyumlu
Bagimli Oldugu Katman: Repo/Model | Config
*/
package com.unizip.desktop.repositories;

import com.unizip.desktop.tools.UserDataFileLockTool;
import com.unizip.desktop.tools.AtomicUserDataWriteTool;
import java.io.IOException;
import java.nio.file.LinkOption;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

public final class HistoryRepository {
    private final Path historyFile;

    public HistoryRepository() {
        this(Path.of("userdata"));
    }

    public HistoryRepository(Path userDataDirectory) {
        this.historyFile = java.util.Objects.requireNonNull(userDataDirectory, "userDataDirectory")
                .resolve("history.log");
    }

    public void append(String line) {
        try {
            UserDataFileLockTool.runLocked(historyFile, () -> Files.writeString(
                    historyFile,
                    line + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND,
                    LinkOption.NOFOLLOW_LINKS
            ));
        } catch (IOException ignored) {
            // Log writing failure must not stop archive operations.
        }
    }

    public List<String> readAll() {
        try {
            if (!Files.exists(historyFile)) {
                return new ArrayList<>();
            }
            return Files.readAllLines(historyFile, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            return new ArrayList<>();
        }
    }

    public void clear() {
        try {
            UserDataFileLockTool.runLocked(historyFile,
                    () -> AtomicUserDataWriteTool.writeUtf8(historyFile, ""));
        } catch (IOException ignored) {
            // Clear failure is non-critical for Community skeleton.
        }
    }
}
