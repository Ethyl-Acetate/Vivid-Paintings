// `ImageLoader.java`: Prepares an image for the upload, which includes compressing it if the player wants that
package com.vividpaintings.client;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.tile.ImageFiles;
import com.vividpaintings.image.Hash;
import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageFile;
import com.vividpaintings.image.ImageLimits;
import com.vividpaintings.image.PixelBuffer;
import com.vividpaintings.image.Pyramid;
import com.vividpaintings.painting.Artwork;

import java.io.IOException;

public final class ImageLoader {
    private static final int MEGABYTE = 1024 * 1024;

    /**
     * An image that is ready to be uploaded, it is already in the disk cache and can be shown
     * @param source       Where it comes from. If it was downloaded this contains the data, so it does not have to be downloaded again
     * @param originalSize The size of the file before anything was changed, in bytes
     */
    public record Prepared(Artwork artwork, ImageSource source, int originalSize, byte[] file, byte[] preview) {
        int total() {
            return file.length + preview.length;
        }
    }

    private ImageLoader() {
    }

    /**
     * Load an image, this takes a while and must not be called on the main thread
     * @param limits What the server accepts
     * @param files  The disk cache
     * @throws UserException if it did not work and the player can do something about it
     */
    static Prepared load(ImageSource source, Compression compression, ImageLimits limits, ImageFiles files) throws IOException, UserException {
        try {
            byte[] data = source.read(limits.maxFileSize(), compression);
            return prepare(source, data, compression, limits, files);
        } catch (ImageLimits.NotEnoughMemoryException | OutOfMemoryError e) {
            VividPaintings.LOGGER.error("Not enough memory to load {}", source.description());
            throw new UserException("memory");
        }
    }

    private static Prepared prepare(ImageSource source, byte[] data, Compression compression, ImageLimits limits,
                                    ImageFiles files) throws IOException, UserException {
        // 1. Remove everything that is not needed to show the image, such as private data
        ImageFile file = null;
        PixelBuffer pixels = null;
        // An image that is too large can still be uploaded after making it smaller
        ImageLimits before = compression.before(limits);
        try {
            if (ImageFile.canStore(data)) {
                file = ImageFile.clean(data);
                before.check(file.info().width(), file.info().height());
            } else {
                // Convert everything else that Java can read, such as BMP
                pixels = ImageCodec.decodeOther(data, before);
                if (pixels == null) throw new UserException("unknown_format");
            }
        } catch (ImageLimits.TooLargeException e) {
            throw new UserException("too_large", limits.maxSide(), limits.maxPixels() / 1_000_000);
        }

        // 2. Compress it if the player wants that
        boolean lossy = file != null && file.isLossy();
        // The server would reject a file that is much bigger than its pixels
        boolean bloated = file != null && file.data().length > file.info().maxFileSize();
        if (file == null || bloated || !compression.isOff()) {
            if (pixels == null) {
                pixels = ImageCodec.decode(file);
            }
            ImageFile encoded = ImageFile.clean(compression.encode(pixels, lossy));
            // A file that is already small can get bigger, then the original is the better choice
            if (file == null || bloated || compression.isSmaller() || encoded.data().length < file.data().length) {
                file = encoded;
                // We have to show what everyone else will see
                if (compression.isSmaller() || encoded.isLossy()) {
                    pixels = null;
                }
            }
        }
        if (file.data().length > limits.maxFileSize()) throw tooLarge(limits.maxFileSize());
        if (pixels == null) {
            pixels = ImageCodec.decode(file);
        }

        // 3. Create the preview
        int width = pixels.width();
        int height = pixels.height();
        boolean alpha = file.info().alpha() && pixels.hasAlpha();
        PixelBuffer small = pixels;
        for (int level = Pyramid.previewLevel(width, height); level > 0; level--) {
            small = small.half();
        }
        byte[] preview = small == pixels ? new byte[0] : ImageCodec.encodePng(small);

        // 4. Cut it into tiles, so it can be shown without downloading our own upload again
        Artwork artwork = new Artwork(Hash.of(file.data()), preview.length == 0 ? "" : Hash.of(preview), width, height, alpha);
        files.save(artwork, true, pixels);
        if (artwork.hasPreview()) {
            files.save(artwork, false, small);
        }
        return new Prepared(artwork, source.isUrl() ? source.withData(data) : source, data.length, file.data(), preview);
    }

    /**
     * Helper to create the error for files that are too big
     */
    static UserException tooLarge(int maxFileSize) {
        return new UserException("file_too_large", maxFileSize / MEGABYTE);
    }
}
