// `TileFile.java`: Several pyramid levels of one image cut into tiles,
// every tile can be read on its own, so nothing has to be decoded twice
package com.vividpaintings.image;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.stream.IntStream;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

public final class TileFile implements Closeable {
    // Marks our files, the last digit is the version of the format
    private static final int MAGIC = 0x4E505431; // `NPT1`

    // Magic, width, height, first level and last level
    private static final int HEADER_SIZE = 5 * Integer.BYTES;

    // Offset and length of one tile
    private static final int ENTRY_SIZE = Long.BYTES + Integer.BYTES;

    // Space for a compressed tile, data that can not be compressed gets a little bigger
    private static final int MAX_COMPRESSED = Pyramid.PADDED * Pyramid.PADDED * 5 + 64;

    private final FileChannel channel;
    private final int width;
    private final int height;
    private final int firstLevel;
    private final int lastLevel;
    private final long[] offsets;
    private final int[] lengths;

    private TileFile(FileChannel channel, int width, int height, int firstLevel, int lastLevel, long[] offsets, int[] lengths) {
        this.channel = channel;
        this.width = width;
        this.height = height;
        this.firstLevel = firstLevel;
        this.lastLevel = lastLevel;
        this.offsets = offsets;
        this.lengths = lengths;
    }

    /**
     * Cut an image into tiles and save them
     * @param target     The file to create, it only appears once it is complete
     * @param pixels     The pixels of `firstLevel`
     * @param width      Width of level 0
     * @param height     Height of level 0
     * @param firstLevel The finest level to save
     * @param lastLevel  The coarsest level to save
     */
    public static void write(Path target, PixelBuffer pixels, int width, int height, int firstLevel, int lastLevel) throws IOException {
        if (pixels.width() != Pyramid.sizeAt(width, firstLevel) || pixels.height() != Pyramid.sizeAt(height, firstLevel)) {
            throw new IOException("The image does not have the announced size");
        }

        int count = countTiles(width, height, firstLevel, lastLevel);
        ByteBuffer table = ByteBuffer.allocate(count * ENTRY_SIZE);
        long offset = HEADER_SIZE + table.capacity();

        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), "tiles", ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temp), 1 << 16))) {
                // 1. Write the header, leave space for the table
                out.writeInt(MAGIC);
                out.writeInt(width);
                out.writeInt(height);
                out.writeInt(firstLevel);
                out.writeInt(lastLevel);
                out.write(new byte[table.capacity()]);

                // 2. Write the tiles of each level, then shrink the image to the next level
                for (int level = firstLevel; level <= lastLevel; level++) {
                    PixelBuffer current = pixels;
                    for (int ty = 0; ty < Pyramid.tilesAt(height, level); ty++) {
                        // Compressing takes the most time, so do it for all tiles of a row at once
                        int row = ty;
                        byte[][] tiles = IntStream.range(0, Pyramid.tilesAt(width, level)).parallel()
                                .mapToObj(tx -> compress(cut(current, tx, row))).toArray(byte[][]::new);
                        for (byte[] tile : tiles) {
                            out.write(tile);
                            table.putLong(offset).putInt(tile.length);
                            offset += tile.length;
                        }
                    }
                    if (level < lastLevel) {
                        pixels = pixels.half();
                    }
                }
            }

            // 3. Fill in the table
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                table.flip();
                long position = HEADER_SIZE;
                while (table.hasRemaining()) {
                    position += channel.write(table, position);
                }
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /**
     * Helper to compress the pixels of a tile
     */
    private static byte[] compress(byte[] pixels) {
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try {
            deflater.setInput(pixels);
            deflater.finish();
            byte[] compressed = new byte[MAX_COMPRESSED];
            return Arrays.copyOf(compressed, deflater.deflate(compressed));
        } finally {
            deflater.end();
        }
    }

    /**
     * Open a file for reading
     * @throws IOException if it is damaged
     */
    public static TileFile open(Path path) throws IOException {
        FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
        try {
            ByteBuffer header = readFully(channel, 0, HEADER_SIZE);
            if (header.getInt() != MAGIC) throw new IOException("Not a tile file: " + path);

            int width = header.getInt();
            int height = header.getInt();
            int firstLevel = header.getInt();
            int lastLevel = header.getInt();
            if (width < 1 || height < 1 || width > ImageLimits.MAX_SIDE || height > ImageLimits.MAX_SIDE || firstLevel < 0 || lastLevel < firstLevel || lastLevel > 30) {
                throw new IOException("Damaged tile file: " + path);
            }

            int count = countTiles(width, height, firstLevel, lastLevel);
            ByteBuffer table = readFully(channel, HEADER_SIZE, Math.multiplyExact(count, ENTRY_SIZE));
            long[] offsets = new long[count];
            int[] lengths = new int[count];
            for (int i = 0; i < count; i++) {
                offsets[i] = table.getLong();
                lengths[i] = table.getInt();
                if (lengths[i] < 0 || lengths[i] > MAX_COMPRESSED) throw new IOException("Damaged tile file: " + path);
            }
            return new TileFile(channel, width, height, firstLevel, lastLevel, offsets, lengths);
        } catch (IOException | RuntimeException e) {
            channel.close();
            throw e instanceof IOException io ? io : new IOException("Damaged tile file: " + path, e);
        }
    }

    /**
     * Check whether the file belongs to an image with this size
     */
    public boolean matches(int expectedWidth, int expectedHeight) {
        return width == expectedWidth && height == expectedHeight;
    }

    public int firstLevel() {
        return firstLevel;
    }

    public int lastLevel() {
        return lastLevel;
    }

    /**
     * Read one tile including its border, can be called from several threads at once
     */
    public PixelBuffer read(int level, int tx, int ty) throws IOException {
        // Get the index
        int index = countTiles(width, height, firstLevel, level - 1) + ty * Pyramid.tilesAt(width, level) + tx;
        ByteBuffer compressed = readFully(channel, offsets[index], lengths[index]);

        int w = paddedSize(width, level, tx);
        int h = paddedSize(height, level, ty);
        byte[] raw = new byte[w * h * 4];
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(compressed);
            int done = 0;
            while (done < raw.length) {
                int n = inflater.inflate(raw, done, raw.length - done);
                if (n == 0) throw new IOException("Incomplete tile");
                done += n;
            }
        } catch (DataFormatException e) {
            throw new IOException("Damaged tile", e);
        } finally {
            inflater.end();
        }

        // Undo the difference to the left pixel
        int[] pixels = new int[w * h];
        int in = 0;
        for (int y = 0; y < h; y++) {
            int left = 0;
            for (int x = 0; x < w; x++) {
                int diff = (raw[in] & 255) << 24 | (raw[in + 1] & 255) << 16 | (raw[in + 2] & 255) << 8 | raw[in + 3] & 255;
                left = addChannels(left, diff);
                pixels[y * w + x] = left;
                in += 4;
            }
        }
        return new PixelBuffer(w, h, pixels);
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }

    /**
     * Helper to get the side length of a tile including its border, tiles at the end can be smaller
     */
    private static int paddedSize(int size, int level, int tile) {
        return Math.min(Pyramid.TILE, Pyramid.sizeAt(size, level) - tile * Pyramid.TILE) + 2 * Pyramid.BORDER;
    }

    /**
     * Helper to count the tiles of a range of levels
     */
    private static int countTiles(int width, int height, int firstLevel, int lastLevel) {
        int count = 0;
        for (int level = firstLevel; level <= lastLevel; level++) {
            count = Math.addExact(count, Math.multiplyExact(Pyramid.tilesAt(width, level), Pyramid.tilesAt(height, level)));
        }
        return count;
    }

    /**
     * Helper to cut out one tile, each pixel is stored as the difference to its left neighbor as this compresses better
     */
    private static byte[] cut(PixelBuffer image, int tx, int ty) {
        int w = paddedSize(image.width(), 0, tx);
        int h = paddedSize(image.height(), 0, ty);
        byte[] out = new byte[w * h * 4];
        int pos = 0;
        for (int y = 0; y < h; y++) {
            // Repeat the outermost pixels where the border leaves the image
            int sy = Math.clamp(ty * Pyramid.TILE + y - Pyramid.BORDER, 0, image.height() - 1);
            int left = 0;
            for (int x = 0; x < w; x++) {
                int sx = Math.clamp(tx * Pyramid.TILE + x - Pyramid.BORDER, 0, image.width() - 1);
                int color = image.pixels()[sy * image.width() + sx];
                for (int shift = 24; shift >= 0; shift -= 8) {
                    out[pos++] = (byte) ((color >>> shift) - (left >>> shift));
                }
                left = color;
            }
        }
        return out;
    }

    /**
     * Helper to add two colors, each channel wraps around on its own
     */
    private static int addChannels(int a, int b) {
        return (a & 0xFF00FF00) + (b & 0xFF00FF00) & 0xFF00FF00 | (a & 0x00FF00FF) + (b & 0x00FF00FF) & 0x00FF00FF;
    }

    /**
     * Helper to read a part of the file completely
     */
    private static ByteBuffer readFully(FileChannel channel, long position, int length) throws IOException {
        if (length < 0) throw new IOException("Negative length");

        ByteBuffer buffer = ByteBuffer.allocate(length);
        while (buffer.hasRemaining()) {
            int n = channel.read(buffer, position + buffer.position());
            if (n < 0) throw new IOException("Unexpected end of file");
        }
        return buffer.flip();
    }
}
