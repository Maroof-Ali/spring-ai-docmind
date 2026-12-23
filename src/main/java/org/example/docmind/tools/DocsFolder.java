package org.example.docmind.tools;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The only folder tools may read: docs-sample/.
 *
 * Path guard (CLAUDE.md rule 6): a tool argument comes from the model, and the model can be tricked
 * (for example by text inside a document). So every file name is checked:
 * - no absolute paths, no ".." parts;
 * - the real path (after following symlinks) must still be inside docs-sample/;
 * - only regular files with an allowed extension.
 */
@Component
public class DocsFolder {

    static final Set<String> TEXT_EXTENSIONS = Set.of(".md", ".txt");
    static final Set<String> LISTED_EXTENSIONS = Set.of(".md", ".txt", ".pdf");

    private final Path root;

    public DocsFolder(@Value("${docmind.docs-folder:docs-sample}") String folder) {
        try {
            Path path = Path.of(folder).toAbsolutePath().normalize();
            Files.createDirectories(path);
            this.root = path.toRealPath();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot open the docs folder " + folder, e);
        }
    }

    public Path root() {
        return root;
    }

    /** Relative names of all documents (md, txt, pdf), sorted. Sub-folders are included. */
    public List<String> listDocuments() {
        try (Stream<Path> files = Files.walk(root, 3)) {
            return files.filter(Files::isRegularFile)
                    .filter(p -> hasExtension(p, LISTED_EXTENSIONS))
                    .map(p -> root.relativize(p).toString().replace('\\', '/'))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Resolve a file name from a tool argument safely.
     *
     * @throws IllegalArgumentException with a plain message the model can read and react to
     */
    public Path resolve(String name, Set<String> allowedExtensions) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("No file name given.");
        }
        Path requested = Path.of(name.trim());
        if (requested.isAbsolute()) {
            throw new IllegalArgumentException("Absolute paths are not allowed. Use a name from listDocuments.");
        }
        for (Path part : requested) {
            if (part.toString().equals("..")) {
                throw new IllegalArgumentException("'..' is not allowed. Use a name from listDocuments.");
            }
        }
        Path candidate = root.resolve(requested).normalize();
        if (!Files.isRegularFile(candidate)) {
            throw new IllegalArgumentException("No such document: " + name + ". Use a name from listDocuments.");
        }
        Path real;
        try {
            real = candidate.toRealPath();   // follows symlinks
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot open " + name);
        }
        if (!real.startsWith(root)) {
            throw new IllegalArgumentException("Access outside the docs folder is not allowed.");
        }
        if (!hasExtension(real, allowedExtensions)) {
            throw new IllegalArgumentException("Only these file types can be read: " + allowedExtensions);
        }
        return real;
    }

    static boolean hasExtension(Path path, Set<String> extensions) {
        String file = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return extensions.stream().anyMatch(file::endsWith);
    }
}
