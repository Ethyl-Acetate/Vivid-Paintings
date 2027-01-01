// `ClipboardTest.java`: Tests how the answers of the clipboard tools are read. Nothing here touches the real clipboard
package com.vividpaintings.client;

import com.vividpaintings.image.ImageCodec;
import com.vividpaintings.image.ImageFile;
import com.vividpaintings.image.PixelBuffer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClipboardTest {
    /**
     * Run the real script, but with our own data instead of the clipboard
     * @param data A PowerShell expression that creates a `DataObject`, or several commands that store it in `$data`
     */
    private static List<ImageSource> runWindows(String data) throws IOException {
        List<String> script = new ArrayList<>();
        int replaced = 0;
        for (String line : Clipboard.windowsScript()) {
            if (line.contains("GetDataObject")) {
                replaced++;
                line = data;
            }
            script.add(line);
        }
        assertEquals(1, replaced);
        return Clipboard.parseWindows(Clipboard.run(Clipboard.windowsCommand(script)), "pasted");
    }

    /**
     * Run the real script with our own data, so the clipboard of this computer is not touched
     */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void windowsScriptReadsAllFormats(@TempDir Path directory) throws Exception {
        String create = "$data = New-Object System.Windows.Forms.DataObject; ";

        // 1. A PNG arrives without any change, also if there is a bitmap as well
        String bitmap = "$data.SetImage((New-Object System.Drawing.Bitmap 7, 5)); ";
        List<ImageSource> images = runWindows(create + bitmap + "$stream = New-Object System.IO.MemoryStream(,[byte[]](0, 10, 13, 26, 255)); " +
                                              "$data.SetData('PNG', $false, $stream)");
        assertEquals(1, images.size());
        assertEquals("pasted", images.get(0).name());
        assertArrayEquals(new byte[]{0, 10, 13, 26, -1}, images.get(0).data());

        // 2. Files with special characters in their name, folders are left out
        Path file = Files.write(directory.resolve("it's a 图片 \u00E9.png"), new byte[1]);
        Path second = Files.write(directory.resolve("b.png"), new byte[1]);
        String files = List.of(file, directory, second).stream().map(path -> "'" + path.toString().replace("'", "''") + "'").collect(Collectors.joining(", "));
        images = runWindows(create + "$data.SetData('FileDrop', [string[]]@(" + files + "))");
        assertEquals(List.of(file.toString(), second.toString()), images.stream().map(ImageSource::location).collect(Collectors.toList()));

        // 3. A screenshot is only a bitmap
        images = runWindows(create + bitmap);
        ImageFile screenshot = ImageFile.clean(images.get(0).data());
        assertEquals(7, screenshot.info().width());
        assertEquals(5, ImageCodec.decode(screenshot).height());

        // 4. Only text, or nothing at all
        assertTrue(runWindows(create + "$data.SetText('hello')").isEmpty());
        assertTrue(runWindows("$data = $null").isEmpty());
        assertThrows(IOException.class, () -> runWindows("throw 'locked'"));
    }

    /**
     * The tool of macOS prints images as hexadecimal numbers
     */
    @Test
    void macImagesAreRead() throws Exception {
        byte[] image = ImageCodec.encodePng(new PixelBuffer(2, 1, new int[]{0xFF123456, 0xFFABCDEF}));
        StringBuilder text = new StringBuilder("\u00ABdata PNGf");
        for (byte b : image) {
            text.append(String.format("%02X", b & 255));
        }
        assertArrayEquals(image, Clipboard.parseMac(text + "\u00BB\n"));
        assertNull(Clipboard.parseMac("some text\n"));
    }

    /**
     * File managers of Linux copy a list of addresses
     */
    @Test
    void linuxFileListsAreRead(@TempDir Path directory) {
        Path file = directory.resolve("a b 图.png");
        String list = "# comment\r\n" + file.toUri() + "\r\nhttps://example.com/a.png\r\nfile://%%%\r\n";
        assertArrayEquals(new String[]{file.toString()}, Clipboard.parseUris(list));
    }

    /**
     * Any text can be in the clipboard, only some of them are useful
     */
    @Test
    void textsAreOnlyUsedIfTheyLeadToAnImage(@TempDir Path directory) throws Exception {
        Path file = Files.write(directory.resolve("image.png"), new byte[1]);
        assertTrue(ImageSource.of(" \"" + file + "\" ").exists());
        assertTrue(ImageSource.of("HTTPS://example.com/folder/my%20image.png?x=1").exists());
        for (String text : new String[]{"", "hello", directory.toString(), "a\u0000b", "file:///nothing", "line 1\nline 2", "<>:|?*"}) {
            assertTrue(!ImageSource.of(text).exists(), text);
        }
        assertEquals("image", ImageSource.of(file.toString()).name());
        assertEquals("photo", ImageSource.of("https://example.com/folder/photo.jpg?token=secret#x").name());
    }
}
