// `ImageCodec.java`: Decodes and encodes image files, colors are converted to sRGB and rotation is applied
package com.vividpaintings.image;

import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;

import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorConvertOp;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;

public final class ImageCodec {
    // Created directly, as mod loaders hide our libraries from the lookup of `ImageIO`
    private static final WebPImageReaderSpi WEBP = new WebPImageReaderSpi();

    /**
     * The size of an image as it is shown, so after applying its rotation
     */
    public record Size(int width, int height) {
    }

    private ImageCodec() {
    }

    /**
     * Read only the size of an image, without decoding its pixels
     * @throws IOException if the format is unknown or the file is damaged
     */
    public static Size readSize(byte[] file) throws IOException {
        ImageFormat format = ImageFormat.detect(file);
        if (format == null) throw new IOException("Unknown image format");

        ImageReader reader = createReader(format);
        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(file))) {
            reader.setInput(input, true, true);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            // Orientations from 5 on swap width and height
            boolean swap = format == ImageFormat.JPEG && MetadataStripper.orientation(file) >= 5;
            return swap ? new Size(height, width) : new Size(width, height);
        } catch (RuntimeException e) {
            // The readers throw all kinds of exceptions on damaged files
            throw new IOException("The image file is damaged", e);
        } finally {
            reader.dispose();
        }
    }

    /**
     * Decode an image at full size
     * @throws IOException if the format is unknown or the file is damaged
     */
    public static PixelBuffer decode(byte[] file) throws IOException {
        ImageFormat format = ImageFormat.detect(file);
        if (format == null) throw new IOException("Unknown image format");

        BufferedImage image;
        ImageReader reader = createReader(format);
        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(file))) {
            reader.setInput(input, true, true);
            image = reader.read(0);
        } catch (RuntimeException e) {
            throw new IOException("The image file is damaged", e);
        } finally {
            reader.dispose();
        }

        PixelBuffer pixels = toPixels(image);
        return format == ImageFormat.JPEG ? rotate(pixels, MetadataStripper.orientation(file)) : pixels;
    }

    /**
     * Convert an image of any color model to plain pixels
     */
    public static PixelBuffer toPixels(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();

        // `getRGB` converts foreign color spaces pixel by pixel, which takes minutes for photos, so convert at once.
        // Gray images are excluded because `ColorConvertOp` changes their brightness
        ColorSpace space = image.getColorModel().getColorSpace();
        if (!space.isCS_sRGB() && space.getType() != ColorSpace.TYPE_GRAY) {
            int type = image.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
            BufferedImage converted = new BufferedImage(width, height, type);
            new ColorConvertOp(null).filter(image, converted);
            image = converted;
        }

        int[] pixels = new int[Math.multiplyExact(width, height)];
        if (space.getType() == ColorSpace.TYPE_GRAY && image.getRaster().getSampleModel().getSampleSize(0) == 8 &&
            image.getRaster().getNumBands() == 1) {
            // Take the stored gray value as it is, `getRGB` would treat it as linear light and brighten it
            int[] row = new int[width];
            for (int y = 0; y < height; y++) {
                image.getRaster().getSamples(0, y, width, 1, 0, row);
                for (int x = 0; x < width; x++) {
                    pixels[y * width + x] = 0xFF000000 | row[x] * 0x010101;
                }
            }
        } else {
            image.getRGB(0, 0, width, height, pixels, 0, width);
        }
        return new PixelBuffer(width, height, pixels);
    }

    /**
     * Encode pixels as a lossless PNG
     */
    public static byte[] encodePng(PixelBuffer pixels) throws IOException {
        int type = pixels.hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage image = new BufferedImage(pixels.width(), pixels.height(), type);
        image.setRGB(0, 0, pixels.width(), pixels.height(), pixels.pixels(), 0, pixels.width());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /**
     * Rotate and mirror an image according to its EXIF orientation
     */
    static PixelBuffer rotate(PixelBuffer in, int orientation) {
        if (orientation <= 1) return in;

        int w = in.width();
        int h = in.height();
        boolean swap = orientation >= 5;
        int outWidth = swap ? h : w;
        int outHeight = swap ? w : h;
        int[] out = new int[w * h];

        for (int y = 0; y < outHeight; y++) {
            for (int x = 0; x < outWidth; x++) {
                // Find the stored pixel that is shown at this position
                int sx = swap ? y : x;
                int sy = swap ? x : y;
                if (orientation == 2 || orientation == 3 || orientation == 7 || orientation == 8) sx = w - 1 - sx;
                if (orientation == 3 || orientation == 4 || orientation == 6 || orientation == 7) sy = h - 1 - sy;
                out[y * outWidth + x] = in.pixels()[sy * w + sx];
            }
        }
        return new PixelBuffer(outWidth, outHeight, out);
    }

    /**
     * Helper to create a reader for the format
     */
    private static ImageReader createReader(ImageFormat format) throws IOException {
        if (format == ImageFormat.WEBP) return WEBP.createReaderInstance(null);

        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format.name());
        if (!readers.hasNext()) throw new IOException("No reader for " + format);
        return readers.next();
    }
}
