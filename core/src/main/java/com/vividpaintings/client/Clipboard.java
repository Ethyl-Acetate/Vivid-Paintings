// `Clipboard.java`: Reads images and files from the clipboard. Minecraft can only read text, and the classes of Java do not work
// while the game is running, as it starts in headless mode. So we ask the tools that come with each operating system
package com.vividpaintings.client;

import com.vividpaintings.VividPaintings;
import com.vividpaintings.client.gui.Text;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

public final class Clipboard {
    // The name of the operating system
    private static final String SYSTEM = System.getProperty("os.name").toLowerCase(Locale.ROOT);

    // The keys to paste something, as they are shown to the player
    public static final String KEYS = SYSTEM.contains("mac") ? "Cmd+V" : "Ctrl+V";

    // The longest time to wait for a tool in seconds, starting PowerShell on a slow computer needs some time
    private static final int TIMEOUT = 20;

    // The most data we accept, in bytes
    private static final int MAX_SIZE = 256 * 1024 * 1024;

    // The first line of the answer tells what follows
    private static final String IMAGE = "image";

    // The first line of the output if files were copied, one path per line follows
    private static final String FILES = "files";

    /**
     * Reads the clipboard of Windows
     * <br>1. Browsers and most other programs offer a PNG, the only format that keeps the transparency
     * <br>2. Files that were copied in the Explorer
     * <br>3. Everything else, such as screenshots
     * <br>It contains no double quotes, as Java does not escape them correctly
     */
    private static final List<String> WINDOWS_SCRIPT = List.of(
            "$ErrorActionPreference = 'Stop'",
            "Add-Type -AssemblyName System.Windows.Forms, System.Drawing",
            "$data = [System.Windows.Forms.Clipboard]::GetDataObject()",
            "$kind = 'none'",
            "$bytes = New-Object byte[] 0",
            "$png = @('PNG', 'image/png') | Where-Object { $data -and $data.GetDataPresent($_, $false) } | Select-Object -First 1",
            "if ($png) { $stream = $data.GetData($png, $false); if ($stream -is [System.IO.MemoryStream]) " +
                    "{ $kind = 'image'; $bytes = $stream.ToArray() } }",
            "if ($kind -eq 'none' -and $data -and $data.GetDataPresent('FileDrop')) " +
                    "{ $kind = 'files'; $bytes = [System.Text.Encoding]::UTF8.GetBytes(($data.GetData('FileDrop') -join [char]10)) }",
            "if ($kind -eq 'none' -and $data -and $data.GetDataPresent('Bitmap')) " +
                    "{ $image = $data.GetData('Bitmap', $true); $stream = New-Object System.IO.MemoryStream; " +
                    "$image.Save($stream, [System.Drawing.Imaging.ImageFormat]::Png); $kind = 'image'; $bytes = $stream.ToArray() }",
            "$out = [Console]::OpenStandardOutput()",
            "$head = [System.Text.Encoding]::ASCII.GetBytes($kind + [char]10)",
            "$out.Write($head, 0, $head.Length)",
            "$out.Write($bytes, 0, $bytes.Length)",
            "$out.Flush()");

    // The start of an image as AppleScript prints it, followed by hexadecimal digits
    // There is a special quotation mark in front of it, we leave it out as its encoding depends on the system
    private static final String MAC_IMAGE = "data PNGf";

    // The formats on Linux, the best one goes first. PNG is lossless, and every program that offers images knows it
    private static final List<String> IMAGE_TYPES = List.of("image/png", "image/webp", "image/jpeg", "image/bmp");

    // The type of copied files on Linux
    private static final String FILE_LIST = "text/uri-list";

    private Clipboard() {
    }

    /**
     * Read the clipboard in the background
     * @param onSuccess Called on the main thread with at least one image
     * @param onError   Called on the main thread with the reason
     */
    public static void read(Consumer<List<ImageSource>> onSuccess, Consumer<Text> onError) {
        ClientPlatform platform = PaintingClient.platform();
        String name = platform.translate(Text.of("pasted_image"));
        // This mostly waits for another program, so it should not block the thread for images
        Thread.ofPlatform().daemon().name("Vivid Paintings clipboard").start(() -> {
            try {
                List<ImageSource> images = read(name);
                platform.execute(() -> onSuccess.accept(images));
            } catch (UserException e) {
                platform.execute(() -> onError.accept(e.text));
            } catch (IOException | RuntimeException e) {
                VividPaintings.LOGGER.error("Could not read the clipboard", e);
                platform.execute(() -> onError.accept(Text.error("clipboard_failed")));
            }
        });
    }

    /**
     * A helper function to ask the tool of the operating system
     * @param name The name for images that are not a file
     */
    private static List<ImageSource> read(String name) throws IOException, UserException {
        List<ImageSource> images;
        if (SYSTEM.contains("win")) {
            images = parseWindows(run(windowsCommand(WINDOWS_SCRIPT)), name);
        } else if (SYSTEM.contains("mac")) {
            images = readMac(name);
        } else {
            images = readLinux(name);
        }
        if (images.isEmpty()) throw new UserException("no_image_in_clipboard");
        return images;
    }

    // ---------- Windows ----------

    /**
     * Get the script that reads the clipboard, one command per line
     */
    static List<String> windowsScript() {
        return WINDOWS_SCRIPT;
    }

    /**
     * Create the command that runs a script with the PowerShell that comes with Windows
     */
    static String[] windowsCommand(List<String> script) {
        String root = System.getenv("SystemRoot");
        // With the full path nobody can offer us another program with the same name
        String program = (root == null ? "C:\\Windows" : root) + "\\System32\\WindowsPowerShell\\v1.0\\powershell.exe";
        // Windows only lets threads with this special mode access the clipboard
        return new String[]{program, "-NoProfile", "-NonInteractive", "-STA", "-Command", String.join("; ", script)};
    }

    /**
     * Read the answer of the script
     * @return the images, empty if there are none
     */
    static List<ImageSource> parseWindows(byte[] answer, String name) throws IOException {
        int end = 0;
        while (end < answer.length && answer[end] != '\n') {
            end++;
        }
        // Even an empty clipboard gets an answer
        if (end == answer.length) throw new IOException("PowerShell gave no answer");

        String kind = new String(answer, 0, end, StandardCharsets.US_ASCII).trim();
        byte[] content = new byte[answer.length - end - 1];
        System.arraycopy(answer, end + 1, content, 0, content.length);
        return switch (kind) {
            case IMAGE -> Collections.singletonList(ImageSource.of(name, content));
            case FILES -> files(new String(content, StandardCharsets.UTF_8).split("\n"));
            default -> Collections.emptyList();
        };
    }

    // ---------- macOS ----------

    /**
     * A helper function to read the clipboard of macOS with a tool of the system
     */
    private static List<ImageSource> readMac(String name) throws IOException {
        // 1. A file that was copied in the Finder, it has to go first as there is also a picture of its icon
        byte[] path = runOrNull("osascript", "-e", "POSIX path of (the clipboard as \u00ABclass furl\u00BB)");
        if (path != null) {
            List<ImageSource> files = files(new String(path, StandardCharsets.UTF_8).split("\n"));
            if (!files.isEmpty()) return files;
        }

        // 2. An image, macOS converts all other formats to PNG
        byte[] image = runOrNull("osascript", "-e", "the clipboard as \u00ABclass PNGf\u00BB");
        byte[] data = image == null ? null : parseMac(new String(image, StandardCharsets.UTF_8));
        return data == null ? Collections.emptyList() : Collections.singletonList(ImageSource.of(name, data));
    }

    /**
     * Read an image that was printed by AppleScript, it looks like `«data PNGf89504E47...»`
     * @return the image, null if it is something else
     */
    static byte[] parseMac(String text) {
        int start = text.indexOf(MAC_IMAGE);
        if (start < 0) return null;

        start += MAC_IMAGE.length();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = start; i + 1 < text.length(); i += 2) {
            int high = Character.digit(text.charAt(i), 16);
            int low = Character.digit(text.charAt(i + 1), 16);
            // The end of the data
            if (high < 0 || low < 0) break;
            out.write(high << 4 | low);
        }
        return out.toByteArray();
    }

    // ---------- Linux ----------

    /**
     * A helper function to read the clipboard of Linux, the tool depends on the kind of desktop
     * @throws UserException if the tool is not installed
     */
    private static List<ImageSource> readLinux(String name) throws IOException, UserException {
        // 1. Find out which tool is installed, there is none that always exists
        boolean wayland = System.getenv("WAYLAND_DISPLAY") != null;
        String[] list = {"wl-paste", "--list-types"};
        String[] get = {"wl-paste", "--no-newline", "--type", null};
        byte[] types = wayland ? runOrNull(list) : null;
        if (types == null) {
            // This one also works on Wayland, as it forwards the clipboard to old programs
            list = new String[]{"xclip", "-selection", "clipboard", "-o", "-t", "TARGETS"};
            get = new String[]{"xclip", "-selection", "clipboard", "-o", "-t", null};
            types = runOrNull(list);
        }
        if (types == null) {
            String tool = wayland ? "wl-paste" : "xclip";
            if (isInstalled(tool)) return Collections.emptyList();
            throw new UserException("no_clipboard_tool", wayland ? "wl-clipboard" : "xclip");
        }

        // 2. Files go first, some file managers also offer a picture of their icon
        List<String> offered = Arrays.asList(new String(types, StandardCharsets.UTF_8).split("\\s+"));
        if (offered.contains(FILE_LIST)) {
            get[get.length - 1] = FILE_LIST;
            byte[] uris = runOrNull(get);
            List<ImageSource> files = uris == null ? Collections.emptyList() : files(parseUris(new String(uris, StandardCharsets.UTF_8)));
            // Browsers use this for the address of an image
            if (!files.isEmpty()) return files;
        }

        // 3. An image
        for (String type : IMAGE_TYPES) {
            if (!offered.contains(type)) continue;

            get[get.length - 1] = type;
            byte[] data = runOrNull(get);
            if (data != null && data.length > 0) return Collections.singletonList(ImageSource.of(name, data));
        }
        return Collections.emptyList();
    }

    /**
     * Get the paths of all files from a list of URIs
     */
    static String[] parseUris(String text) {
        List<String> paths = new ArrayList<>();
        for (String line : text.split("\\r?\\n")) {
            // Lines with a # are comments
            if (!line.startsWith("file:")) continue;
            try {
                paths.add(Paths.get(URI.create(line.trim())).toString());
            } catch (RuntimeException e) {
                // It could be on another computer
                VividPaintings.LOGGER.warn("The clipboard contains a file with an invalid address");
            }
        }
        return paths.toArray(new String[0]);
    }

    /**
     * Helper to check whether a program can be found on this computer
     */
    private static boolean isInstalled(String tool) {
        String path = System.getenv("PATH");
        if (path == null) return false;
        for (String folder : path.split(File.pathSeparator)) {
            if (new File(folder, tool).canExecute()) return true;
        }
        return false;
    }

    // ---------- All systems ----------

    /**
     * Helper to create sources for files, everything that is not a file is left out, such as folders
     */
    private static List<ImageSource> files(String[] paths) {
        List<ImageSource> sources = new ArrayList<>();
        for (String path : paths) {
            String cleaned = path.trim();
            if (!cleaned.isEmpty() && ImageSource.isFile(cleaned)) {
                sources.add(ImageSource.of(Path.of(cleaned).toString()));
            }
        }
        return sources;
    }

    /**
     * Run a command that is allowed to fail, for example because the clipboard contains something else
     * @return what it printed, null if it failed or if it does not exist
     */
    private static byte[] runOrNull(String... command) {
        try {
            return run(command);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Run a command and wait until it is finished
     * @return what it printed
     * @throws IOException if it failed
     */
    static byte[] run(String... command) throws IOException {
        // Nobody reads the error output, so it must not fill up a buffer
        File nowhere = new File(File.separatorChar == '\\' ? "NUL" : "/dev/null");
        Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.to(nowhere)).start();

        // Reading can block forever, so do it in a thread that we can give up on
        FutureTask<byte[]> task = new FutureTask<>(() -> {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = process.getInputStream()) {
                byte[] buffer = new byte[1 << 16];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    out.write(buffer, 0, n);
                    if (out.size() > MAX_SIZE) throw new IOException("The clipboard contains too much data");
                }
            }
            int code = process.waitFor();
            if (code != 0) throw new IOException(command[0] + " failed with code " + code);
            return out.toByteArray();
        });
        Thread.ofPlatform().daemon().name("Vivid Paintings clipboard reader").start(task);
        try {
            // We have nothing to say to it
            process.getOutputStream().close();
            return task.get(TIMEOUT, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new IOException(command[0] + " did not answer", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        } catch (ExecutionException e) {
            throw new IOException(e.getCause().getMessage(), e.getCause());
        } finally {
            process.destroyForcibly();
        }
    }
}
