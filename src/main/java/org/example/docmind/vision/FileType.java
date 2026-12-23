package org.example.docmind.vision;

import org.example.docmind.common.BadRequestException;
import org.springframework.util.MimeType;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Finds the real file type from the first bytes ("magic numbers").
 * We do not trust the file name or the Content-Type the client sends: both are easy to fake.
 */
public enum FileType {
    PNG("image/png"),
    JPEG("image/jpeg"),
    WEBP("image/webp"),
    PDF("application/pdf");

    private final MimeType mimeType;

    FileType(String mimeType) {
        this.mimeType = MimeType.valueOf(mimeType);
    }

    public MimeType mimeType() {
        return mimeType;
    }

    public boolean isImage() {
        return this != PDF;
    }

    public static FileType detect(byte[] bytes) {
        if (startsWith(bytes, new byte[]{(byte) 0x89, 'P', 'N', 'G'})) {
            return PNG;
        }
        if (startsWith(bytes, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF})) {
            return JPEG;
        }
        if (bytes.length >= 12 && startsWith(bytes, "RIFF".getBytes(StandardCharsets.US_ASCII))
                && Arrays.equals(Arrays.copyOfRange(bytes, 8, 12), "WEBP".getBytes(StandardCharsets.US_ASCII))) {
            return WEBP;
        }
        if (startsWith(bytes, "%PDF-".getBytes(StandardCharsets.US_ASCII))) {
            return PDF;
        }
        throw new BadRequestException("Unsupported file type. Use PNG, JPEG, WEBP or PDF.");
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        return bytes.length >= prefix.length && Arrays.equals(Arrays.copyOf(bytes, prefix.length), prefix);
    }
}
