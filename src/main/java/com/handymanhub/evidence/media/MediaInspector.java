package com.handymanhub.evidence.media;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;

/**
 * Reads photo files by their bytes, not by what the client says they are, and
 * removes the metadata that could tell where or with what they were taken. The
 * image data is copied unchanged, never re-encoded.
 */
public final class MediaInspector {

    private static final String JPEG = "image/jpeg";
    private static final String WEBP = "image/webp";

    // JPEG markers: the byte after 0xFF.
    private static final int TEM = 0x01;
    private static final int RST0 = 0xD0;
    private static final int RST7 = 0xD7;
    private static final int SOI = 0xD8;
    private static final int EOI = 0xD9;
    private static final int SOS = 0xDA;
    private static final int APP1 = 0xE1;   // EXIF and XMP
    private static final int APP13 = 0xED;  // Photoshop and IPTC

    // Bits of the first byte of a WebP VP8X chunk.
    private static final int VP8X_EXIF = 0x08;
    private static final int VP8X_XMP = 0x04;

    private MediaInspector() {}

    /** image/jpeg or image/webp, by the file's first bytes; empty for anything else. */
    public static Optional<String> sniff(byte[] bytes) {
        if (bytes.length >= 3 && unsigned(bytes, 0) == 0xFF && unsigned(bytes, 1) == SOI
                && unsigned(bytes, 2) == 0xFF) {
            return Optional.of(JPEG);
        }
        if (bytes.length >= 12 && fourCc(bytes, 0).equals("RIFF") && fourCc(bytes, 8).equals("WEBP")) {
            return Optional.of(WEBP);
        }
        return Optional.empty();
    }

    /**
     * The file without its metadata. Whatever follows the end of the image is
     * dropped too: phones append further pictures and videos there, with
     * metadata of their own.
     *
     * @throws IllegalArgumentException if the file is truncated or is not a valid file of that type
     */
    public static byte[] stripMetadata(byte[] bytes, String mime) {
        if (!sniff(bytes).equals(Optional.of(mime))) {
            throw new IllegalArgumentException("Not a " + mime + " file");
        }
        return mime.equals(JPEG) ? stripJpeg(bytes) : stripWebp(bytes);
    }

    private static byte[] stripJpeg(byte[] in) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        out.write(in, 0, 2);
        boolean imageData = false;
        int pos = 2;
        while (true) {
            require(pos + 1 < in.length && unsigned(in, pos) == 0xFF);
            int marker = unsigned(in, pos + 1);
            if (marker == 0xFF) {           // a fill byte before the marker
                out.write(0xFF);
                pos++;
            } else if (marker == EOI) {
                require(imageData);
                out.write(in, pos, 2);
                return out.toByteArray();
            } else if (marker == TEM || (marker >= RST0 && marker <= RST7)) {
                out.write(in, pos, 2);      // no length field
                pos += 2;
            } else {
                require(marker != 0 && marker != SOI && pos + 3 < in.length);
                int length = (unsigned(in, pos + 2) << 8) | unsigned(in, pos + 3);
                int end = pos + 2 + length;
                require(length >= 2 && end <= in.length);
                if (marker != APP1 && marker != APP13) {
                    out.write(in, pos, end - pos);
                }
                pos = end;
                if (marker == SOS) {
                    int next = endOfScan(in, pos);
                    out.write(in, pos, next - pos);
                    pos = next;
                    imageData = true;
                }
            }
        }
    }

    // In compressed data 0xFF is followed by 0x00 or a restart marker; anything
    // else is the next marker of the file.
    private static int endOfScan(byte[] in, int from) {
        for (int i = from; i + 1 < in.length; i++) {
            if (unsigned(in, i) == 0xFF) {
                int next = unsigned(in, i + 1);
                if (next != 0 && (next < RST0 || next > RST7)) {
                    return i;
                }
            }
        }
        throw invalid();
    }

    private static byte[] stripWebp(byte[] in) {
        long riffEnd = 8 + littleEndian(in, 4);
        require(riffEnd <= in.length);
        int end = (int) riffEnd;
        ByteArrayOutputStream out = new ByteArrayOutputStream(end);
        out.write(in, 0, 12);
        boolean imageData = false;
        int pos = 12;
        while (pos < end) {
            require(pos + 8 <= end);
            String type = fourCc(in, pos);
            long size = littleEndian(in, pos + 4);
            long next = pos + 8 + size + (size & 1);   // chunks are padded to even sizes
            require(next <= end);
            int length = (int) next - pos;
            if (type.equals("VP8X")) {
                require(size >= 10);
                byte[] chunk = Arrays.copyOfRange(in, pos, (int) next);
                chunk[8] &= (byte) ~(VP8X_EXIF | VP8X_XMP);
                out.write(chunk, 0, length);
            } else if (!type.equals("EXIF") && !type.equals("XMP ")) {
                imageData |= type.equals("VP8 ") || type.equals("VP8L") || type.equals("ANMF");
                out.write(in, pos, length);
            }
            pos = (int) next;
        }
        require(imageData);
        byte[] result = out.toByteArray();
        ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).putInt(4, result.length - 8);
        return result;
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw invalid();
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("The file is truncated or invalid");
    }

    private static int unsigned(byte[] bytes, int index) {
        return bytes[index] & 0xFF;
    }

    private static long littleEndian(byte[] bytes, int index) {
        return ByteBuffer.wrap(bytes, index, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() & 0xFFFF_FFFFL;
    }

    private static String fourCc(byte[] bytes, int index) {
        return new String(bytes, index, 4, StandardCharsets.ISO_8859_1);
    }
}
