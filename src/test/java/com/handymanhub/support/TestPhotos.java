package com.handymanhub.support;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Small photos built in code. Pixels and WebP image data are random, so that two
 * calls never give the same file: tests share one database, where an equal photo
 * would count as recycled.
 */
public final class TestPhotos {

    private TestPhotos() {}

    public static byte[] jpeg(int width, int height) {
        return jpeg(width, height, false);
    }

    public static byte[] jpeg(int width, int height, boolean progressive) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, ThreadLocalRandom.current().nextInt());
            }
        }
        try {
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (progressive) {
                param.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
                writer.setOutput(stream);
                writer.write(null, new IIOImage(image, null, null), param);
            } finally {
                writer.dispose();
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static byte[] png() {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The JPEG with an EXIF segment right after SOI, as a camera writes it. */
    public static byte[] withExif(byte[] jpeg) {
        return withSegment(jpeg, 0xE1, "Exif\0\0GPS 28.6139N 77.2090E");
    }

    /** The JPEG with one more segment right after SOI. */
    public static byte[] withSegment(byte[] jpeg, int marker, String payload) {
        byte[] data = payload.getBytes(StandardCharsets.ISO_8859_1);
        ByteBuffer out = ByteBuffer.allocate(jpeg.length + 4 + data.length);
        out.put(jpeg, 0, 2);
        out.put((byte) 0xFF).put((byte) marker).putShort((short) (data.length + 2)).put(data);
        out.put(jpeg, 2, jpeg.length - 2);
        return out.array();
    }

    /** A minimal extended WebP: VP8X and image data, plus EXIF and XMP chunks if asked. */
    public static byte[] webp(boolean exif, boolean xmp) {
        byte[] image = new byte[17]; // odd, so it needs a pad byte
        ThreadLocalRandom.current().nextBytes(image);
        byte[] header = new byte[10];
        header[0] = (byte) (0x20 | (exif ? 0x08 : 0) | (xmp ? 0x04 : 0)); // 0x20: ICC, must survive

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes("WEBP".getBytes(StandardCharsets.US_ASCII));
        chunk(body, "VP8X", header);
        chunk(body, "VP8 ", image);
        if (exif) {
            chunk(body, "EXIF", "Exif\0\0GPS 28.6139N".getBytes(StandardCharsets.ISO_8859_1));
        }
        if (xmp) {
            chunk(body, "XMP ", "<x:xmpmeta/>".getBytes(StandardCharsets.US_ASCII));
        }
        return ByteBuffer.allocate(8 + body.size()).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".getBytes(StandardCharsets.US_ASCII))
                .putInt(body.size())
                .put(body.toByteArray())
                .array();
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] payload) {
        out.writeBytes(type.getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(payload.length).array());
        out.writeBytes(payload);
        if (payload.length % 2 == 1) {
            out.write(0);
        }
    }
}
