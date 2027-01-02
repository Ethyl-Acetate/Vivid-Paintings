// `ImageCodec.java`: Decodes and encodes image files, colors are converted to sRGB and rotation is applied
package com.vividpaintings.image;

import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;

import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorConvertOp;
import java.awt.image.DataBufferInt;
import java.awt.image.DirectColorModel;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

public final class ImageCodec {
    // Created directly, as mod loaders hide our libraries from the lookup of `ImageIO`
    private static final WebPImageReaderSpi WEBP = new WebPImageReaderSpi();

    // Bytes per pixel to decode a format we do not know, the most expensive common one is an animated WebP
    private static final int UNKNOWN_FORMAT_MEMORY = 32;

    private ImageCodec() {
    }

    /**
     * Decode an image at full size
     * @throws IOException if the file is damaged or if there is not enough memory
     */
    public static PixelBuffer decode(ImageFile file) throws IOException {
        ImageInfo info = file.info();
        ImageLimits.checkMemory(info.memoryNeeded(file.data().length));
        PixelBuffer pixels = toPixels(read(createReader(info.format()), file.data(), null, 1));
        return rotate(pixels, info.orientation());
    }

    /**
     * Decode only as many pixels as necessary to see what an image shows, this needs much less memory and time
     * @param side The longer side of the result is not smaller than this, unless the image itself is smaller
     * @throws IOException if the file is damaged or if there is not enough memory
     */
    public static PixelBuffer decodeCoarse(ImageFile file, int side) throws IOException {
        ImageInfo info = file.info();
        // All other readers leave out pixels while they decode
        if (info.format() == ImageFormat.WEBP) {
            ImageLimits.checkMemory(info.memoryNeeded(file.data().length));
        }
        int step = Math.max(1, Math.max(info.width(), info.height()) / side);
        return rotate(toPixels(read(createReader(info.format()), file.data(), null, step)), info.orientation());
    }

    /**
     * Decode a file whose format we do not store, such as BMP, or the first frame of an animated one
     * @param limits Checked before decoding, as even a tiny file can contain a gigantic image
     * @return       the pixels, null if the format is unknown
     */
    public static PixelBuffer decodeOther(byte[] file, ImageLimits limits) throws IOException {
        ImageReader reader = null;
        if (ImageFormat.detect(file) == ImageFormat.WEBP) {
            reader = createReader(ImageFormat.WEBP);
        } else {
            try (ImageInputStream input = openStream(file)) {
                Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
                if (readers.hasNext()) {
                    reader = readers.next();
                }
            }
        }
        return reader == null ? null : toPixels(read(reader, file, limits, 1));
    }

    /**
     * A helper function to let a reader decode a file
     * @param limits The allowed size, null if it was already checked
     * @param step   Only take one of this many pixels in both directions
     */
    private static BufferedImage read(ImageReader reader, byte[] file, ImageLimits limits, int step) throws IOException {
        try (ImageInputStream input = openStream(file)) {
            reader.setInput(input, true, true);
            if (limits != null) {
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                limits.check(width, height);
                ImageLimits.checkMemory((long) width * height * UNKNOWN_FORMAT_MEMORY + file.length);
            }
            if (step == 1) return reader.read(0);
            ImageReadParam param = reader.getDefaultReadParam();
            param.setSourceSubsampling(step, step, 0, 0);
            return reader.read(0, param);
        } catch (RuntimeException e) {
            // The readers throw all kinds of exceptions on damaged files
            throw new IOException("The image file is damaged", e);
        } finally {
            reader.dispose();
        }
    }

    private static ImageInputStream openStream(byte[] file) {
        return new MemoryCacheImageInputStream(new ByteArrayInputStream(file));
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
     * Encode pixels as a JPEG, which has no transparency
     * @param quality From 1 to 100, a lower one creates a smaller file
     */
    public static byte[] encodeJpeg(PixelBuffer pixels, int quality) throws IOException {
        // Use the pixels directly, a copy of a big image would need a lot of memory. The alpha channel is ignored
        DirectColorModel colors = new DirectColorModel(24, 0xFF0000, 0xFF00, 0xFF);
        DataBufferInt buffer = new DataBufferInt(pixels.pixels(), pixels.pixels().length);
        WritableRaster raster = Raster.createPackedRaster(buffer, pixels.width(), pixels.height(), pixels.width(), colors.getMasks(), null);
        BufferedImage image = new BufferedImage(colors, raster, false, null);

        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream stream = new MemoryCacheImageOutputStream(out)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality / 100f);
            writer.setOutput(stream);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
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
