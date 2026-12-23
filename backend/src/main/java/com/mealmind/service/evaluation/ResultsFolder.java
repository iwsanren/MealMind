package com.mealmind.service.evaluation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;

/**
 * The evaluation results folder. Every path is checked here to stay inside it (symbolic links included) before
 * anything is opened. Callers still check the shape of a name that comes from outside.
 */
final class ResultsFolder {

    private static final long MAX_FILE_BYTES = 25L * 1024 * 1024;

    private final Path root;

    ResultsFolder(String resultsDir) {
        this.root = Path.of(resultsDir).toAbsolutePath().normalize();
    }

    Path root() {
        return root;
    }

    /** A direct subfolder, only if it really lies inside the root. */
    Optional<Path> subfolder(String name) {
        if (!Files.isDirectory(root)) {
            return Optional.empty();
        }
        Path dir = root.resolve(name).normalize();
        if (!dir.startsWith(root) || dir.equals(root) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        try {
            return dir.toRealPath().startsWith(root.toRealPath()) ? Optional.of(dir) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** A file of a subfolder: a regular file (never a link) of a sane size. */
    static Optional<Path> regularFile(Path dir, String name) {
        Path file = dir.resolve(name);
        try {
            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) <= MAX_FILE_BYTES) {
                return Optional.of(file);
            }
        } catch (IOException ignored) {
            // treated as missing
        }
        return Optional.empty();
    }
}
