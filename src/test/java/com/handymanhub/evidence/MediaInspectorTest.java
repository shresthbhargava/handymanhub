package com.handymanhub.evidence;

import com.handymanhub.evidence.media.MediaInspector;
import com.handymanhub.support.TestPhotos;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class MediaInspectorTest {

    private static final String JPEG = "image/jpeg";
    private static final String WEBP = "image/webp";

    @Test
    void sniffsJpegAndWebpButNotPng() {
        assertEquals(Optional.of(JPEG), MediaInspector.sniff(TestPhotos.jpeg(8, 8)));
        assertEquals(Optional.of(WEBP), MediaInspector.sniff(TestPhotos.webp(true, false)));
        assertEquals(Optional.empty(), MediaInspector.sniff(TestPhotos.png()));
        assertEquals(Optional.empty(), MediaInspector.sniff(new byte[0]));
        assertEquals(Optional.empty(), MediaInspector.sniff(new byte[] {(byte) 0xFF, (byte) 0xD8}));
        assertEquals(Optional.empty(), MediaInspector.sniff(ascii("RIFF\0\0\0\0WAVE")));
    }

    @Test
    void stripsExifFromJpegAndTheImageStillDecodes() throws IOException {
        byte[] plain = TestPhotos.jpeg(40, 30);
        byte[] tagged = TestPhotos.withSegment(TestPhotos.withSegment(TestPhotos.withExif(plain),
                0xE1, "http://ns.adobe.com/xap/1.0/\0<x:xmpmeta/>"), 0xED, "Photoshop 3.0\0city");

        byte[] cleaned = MediaInspector.stripMetadata(tagged, JPEG);

        assertFalse(contains(cleaned, "Exif"));
        assertFalse(contains(cleaned, "xmpmeta"));
        assertFalse(contains(cleaned, "Photoshop"));
        assertArrayEquals(plain, cleaned);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(cleaned));
        assertEquals(40, image.getWidth());
        assertEquals(30, image.getHeight());
    }

    // A progressive JPEG has several scans with tables between them.
    @Test
    void progressiveJpegKeepsAllItsScans() throws IOException {
        byte[] plain = TestPhotos.jpeg(64, 64, true);

        assertArrayEquals(plain, MediaInspector.stripMetadata(TestPhotos.withExif(plain), JPEG));
    }

    // Phones append further images (with their own EXIF) and videos after the
    // end of the photo; decoders ignore them, so nobody would notice them.
    @Test
    void anythingAfterTheEndOfAJpegIsDropped() {
        byte[] plain = TestPhotos.jpeg(8, 8);
        byte[] appended = concat(plain, TestPhotos.withExif(TestPhotos.jpeg(8, 8)));

        assertArrayEquals(plain, MediaInspector.stripMetadata(appended, JPEG));
    }

    @Test
    void stripsExifChunkFromWebpAndFixesHeaders() {
        byte[] tagged = TestPhotos.webp(true, true);

        byte[] cleaned = MediaInspector.stripMetadata(tagged, WEBP);

        assertFalse(contains(cleaned, "EXIF"));
        assertFalse(contains(cleaned, "Exif"));
        assertFalse(contains(cleaned, "XMP "));
        assertFalse(contains(cleaned, "xmpmeta"));
        assertTrue(contains(cleaned, "VP8 "));
        assertEquals(cleaned.length - 8, ByteBuffer.wrap(cleaned).order(ByteOrder.LITTLE_ENDIAN).getInt(4));
        assertEquals(0x20, cleaned[20], "only the ICC flag is left in VP8X");
        // RIFF header, VP8X (8 + 10), VP8 (8 + 17 + pad).
        assertEquals(12 + 18 + 26, cleaned.length);
    }

    @Test
    void cleanFilesComeBackByteIdentical() {
        byte[] jpeg = TestPhotos.jpeg(16, 16);
        byte[] webp = TestPhotos.webp(false, false);

        assertArrayEquals(jpeg, MediaInspector.stripMetadata(jpeg, JPEG));
        assertArrayEquals(webp, MediaInspector.stripMetadata(webp, WEBP));
    }

    @Test
    void truncatedFileIsRejected() {
        byte[] jpeg = TestPhotos.withExif(TestPhotos.jpeg(16, 16));
        byte[] webp = TestPhotos.webp(true, false);

        // Inside SOI, inside a segment header and body, inside the scan, before EOI.
        for (int length : new int[] {3, 5, 12, jpeg.length - 10, jpeg.length - 1}) {
            assertRejected(Arrays.copyOf(jpeg, length), JPEG);
        }
        for (int length : new int[] {11, 12, 15, 25, webp.length - 1}) {
            assertRejected(Arrays.copyOf(webp, length), WEBP);
        }
    }

    @Test
    void invalidFileIsRejected() {
        assertRejected(TestPhotos.png(), JPEG);
        assertRejected(TestPhotos.jpeg(8, 8), WEBP);
        // No image at all.
        assertRejected(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9}, JPEG);
        // A segment shorter than its own length field.
        assertRejected(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 1, 0, 0}, JPEG);
        // A chunk that claims far more than the file holds.
        byte[] webp = TestPhotos.webp(false, false);
        ByteBuffer.wrap(webp).order(ByteOrder.LITTLE_ENDIAN).putInt(16, -1);
        assertRejected(webp, WEBP);
    }

    private static void assertRejected(byte[] bytes, String mime) {
        assertThrows(IllegalArgumentException.class, () -> MediaInspector.stripMetadata(bytes, mime),
                mime + " of " + bytes.length + " bytes");
    }

    private static boolean contains(byte[] bytes, String text) {
        return new String(bytes, StandardCharsets.ISO_8859_1).contains(text);
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] both = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        return both;
    }
}
