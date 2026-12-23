package org.example.docmind.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Small notes saved as files in data/notes/. Deleting needs a person's approval:
 * {@code requiresConfirmation = true} makes Spring AI pause before running it.
 */
@Component
public class NoteTools {

    private static final Logger log = LoggerFactory.getLogger(NoteTools.class);
    private static final Pattern VALID_NAME = Pattern.compile("[a-z0-9-]{1,40}");
    private static final int MAX_NOTE_CHARS = 2_000;

    private final Path folder;

    public NoteTools(@Value("${docmind.notes-folder:data/notes}") String folder) {
        this.folder = Path.of(folder).toAbsolutePath().normalize();
    }

    @Tool(description = "Save a short note. Overwrites a note with the same name.")
    public String saveNote(@ToolParam(description = "Note name: lowercase letters, digits and '-', at most 40 characters") String name,
                           @ToolParam(description = "Note text, at most 2000 characters") String text,
                           ToolContext toolContext) {
        Path file = noteFile(name);
        if (text == null || text.length() > MAX_NOTE_CHARS) {
            throw new IllegalArgumentException("Note text must be 1 to " + MAX_NOTE_CHARS + " characters.");
        }
        try {
            Files.createDirectories(folder);
            Files.writeString(file, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        // ToolContext: data from our app (not from the model) that the tool can read.
        log.info("Note '{}' saved (request {})", name, toolContext.getContext().get("requestId"));
        return "Saved note " + name;
    }

    @Tool(description = "List the names of the saved notes.")
    public List<String> listNotes() {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(p -> p.getFileName().toString())
                    .filter(n -> n.endsWith(".txt"))
                    .map(n -> n.substring(0, n.length() - 4))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Tool(description = "Delete a saved note. A person must approve this before it runs.", requiresConfirmation = true)
    public String deleteNote(@ToolParam(description = "Name of the note to delete") String name) {
        Path file = noteFile(name);
        try {
            return Files.deleteIfExists(file) ? "Deleted note " + name : "There is no note called " + name;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Path noteFile(String name) {
        if (name == null || !VALID_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid note name. Use lowercase letters, digits and '-', at most 40 characters.");
        }
        return folder.resolve(name + ".txt");
    }
}
