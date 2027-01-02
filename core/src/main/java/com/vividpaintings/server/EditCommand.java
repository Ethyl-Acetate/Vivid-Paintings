// `EditCommand.java`: Changes paintings with a command, so command blocks can control them
package com.vividpaintings.server;

import com.vividpaintings.Config;
import com.vividpaintings.command.CommandText;
import com.vividpaintings.painting.Coloring;
import com.vividpaintings.painting.CropWindow;
import com.vividpaintings.painting.Dye;
import com.vividpaintings.painting.GalleryEntry;
import com.vividpaintings.painting.PaintingData;
import com.vividpaintings.painting.PaintingStyle;
import com.vividpaintings.painting.Slideshow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Everything has the same limits as in the menu of the painting. Only a lock has no effect here
 */
final class EditCommand {
    // Stands for no frame and for no tint
    private static final String NONE = "none";

    // Blocks without a mod belong to Minecraft
    private static final String DEFAULT_NAMESPACE = "minecraft:";

    private final PaintingServer server;

    /**
     * Everything that can be changed
     */
    private enum Option {
        IMAGE,
        SIZE,
        ALIGNMENT,
        ROTATION,
        MIRROR,
        OFFSET,
        FRAME,
        BACKGROUND,
        GLOW,
        FLAT,
        TWO_SIDED,
        FILTER,
        CROP,
        BRIGHTNESS,
        TINT,
        OPACITY,
        LOCKED,
        PAGE;

        private String command() {
            return name().toLowerCase(Locale.ROOT);
        }

        private static Option find(String name) {
            return Arrays.stream(values()).filter(option -> option.command().equalsIgnoreCase(name)).findFirst().orElse(null);
        }
    }

    /**
     * What the command does to each painting
     */
    private interface Change {
        /**
         * Change a painting
         * @return the name of the error, null if it worked
         */
        String apply(WorldPainting painting);
    }

    /**
     * Creates the new style of a painting
     */
    private interface StyleChange {
        PaintingStyle apply(PaintingData data);
    }

    EditCommand(PaintingServer server) {
        this.server = server;
    }

    /**
     * Change some paintings
     * @param text The name of the option and its new value
     * @return     the number of paintings that are different now
     */
    int run(CommandUser user, List<? extends WorldPainting> targets, String text) {
        // 1. Find out what to do
        if (targets.isEmpty()) {
            user.fail("command.edit_none");
            return 0;
        }
        String name = CommandText.first(text);
        Option option = Option.find(name);
        if (option == null) {
            user.fail("command.edit_unknown", name);
            return 0;
        }
        Change change = parse(user, option, CommandText.rest(text));
        if (change == null) return 0;

        // 2. Do it with each of them, paintings that can not be changed do not stop the others
        int changed = 0;
        Set<String> errors = new LinkedHashSet<>();
        for (WorldPainting painting : targets) {
            String error = change.apply(painting);
            if (error == null) {
                changed++;
            } else {
                errors.add(error);
            }
        }

        // 3. Tell the result
        if (changed > 0) {
            user.reply("command.edited", changed, targets.size());
        }
        errors.forEach(error -> user.fail("error." + error));
        return changed;
    }

    /**
     * A helper function to read the new value, and to tell the user if it is not valid
     * @return what to do with each painting, null if the value is not valid
     */
    private Change parse(CommandUser user, Option option, String value) {
        Change change = switch (option) {
            case IMAGE -> parseImage(user, value);
            case SIZE -> parseSize(value);
            case ALIGNMENT -> {
                PaintingStyle.Alignment alignment = find(PaintingStyle.Alignment.values(), value);
                yield alignment == null ? null : style(data -> fitted(data, data.style().withAlignment(alignment)));
            }
            case ROTATION -> parseRotation(value);
            case MIRROR -> {
                PaintingStyle.Mirroring mirror = find(PaintingStyle.Mirroring.values(), value);
                yield mirror == null ? null : style(data -> data.style().withMirror(mirror));
            }
            case OFFSET -> parseOffset(value);
            case FRAME -> {
                String block = value.equalsIgnoreCase(NONE) ? "" : findBlock(value);
                yield block == null ? null : style(data -> data.style().withFrame(block));
            }
            case BACKGROUND -> {
                String background = colors().contains(value) ? value : findBlock(value);
                yield background == null ? null : style(data -> data.style().withBackground(background));
            }
            case GLOW -> parseGlow(value);
            case FLAT -> {
                Boolean flat = parseSwitch(value);
                yield flat == null ? null : style(data -> data.style().withFlat(flat));
            }
            case TWO_SIDED -> {
                Boolean twoSided = parseSwitch(value);
                yield twoSided == null ? null : style(data -> data.style().withTwoSided(twoSided));
            }
            case FILTER -> {
                PaintingStyle.Filter filter = find(PaintingStyle.Filter.values(), value);
                yield filter == null ? null : style(data -> data.style().withFilter(filter));
            }
            case CROP -> parseCrop(value);
            case BRIGHTNESS -> {
                int[] brightness = parseNumbers(value, 1, 1, 0, Coloring.MAX_BRIGHTNESS);
                yield brightness == null ? null : coloring(coloring -> coloring.withBrightness(brightness[0]));
            }
            case TINT -> {
                int tint = parseTint(value);
                yield tint < 0 ? null : coloring(coloring -> coloring.withTint(tint));
            }
            case OPACITY -> {
                int[] opacity = parseNumbers(value, 1, 1, Coloring.MIN_OPACITY, Coloring.MAX_OPACITY);
                yield opacity == null ? null : coloring(coloring -> coloring.withOpacity(opacity[0]));
            }
            case LOCKED -> {
                Boolean locked = parseSwitch(value);
                yield locked == null ? null : painting -> change(painting, painting.state().data().withLocked(locked));
            }
            case PAGE -> {
                int[] page = parseNumbers(value, 1, 1, 1, Slideshow.MAX_SLIDES);
                // Players count from 1
                yield page == null ? null : painting -> painting.showPage(page[0] - 1);
            }
        };
        // The search for an image already explained what is wrong
        if (change == null && option != Option.IMAGE) {
            user.fail("command.edit_usage." + option.command());
        }
        return change;
    }

    // ---------- Values ----------

    /**
     * Helper to find an option by its name
     * @return the option, null if there is none
     */
    private static <E extends Enum<E>> E find(E[] options, String name) {
        return Arrays.stream(options).filter(option -> option.name().equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    /**
     * Helper to read a switch
     * @return its value, null if it is not valid
     */
    private static Boolean parseSwitch(String value) {
        if (value.equalsIgnoreCase("true")) return Boolean.TRUE;
        return value.equalsIgnoreCase("false") ? Boolean.FALSE : null;
    }

    /**
     * Helper to read some whole numbers
     * @param fewest The smallest amount of numbers
     * @param most   The largest amount of numbers
     * @return       the numbers, null if one of them is not valid
     */
    private static int[] parseNumbers(String value, int fewest, int most, int min, int max) {
        String[] words = value.trim().split(" +");
        if (words.length < fewest || words.length > most) return null;

        int[] numbers = new int[words.length];
        for (int i = 0; i < words.length; i++) {
            try {
                numbers[i] = Integer.parseInt(words[i]);
            } catch (NumberFormatException e) {
                return null;
            }
            if (numbers[i] < min || numbers[i] > max) return null;
        }
        return numbers;
    }

    /**
     * Helper to find a block that a painting can be made of
     * @return its complete ID, null if there is none
     */
    private String findBlock(String value) {
        String id = value.toLowerCase(Locale.ROOT);
        if (!id.contains(":")) {
            id = DEFAULT_NAMESPACE + id;
        }
        return PaintingStyle.isBlock(id) && server.platform().blocks().contains(id) ? id : null;
    }

    private static List<String> colors() {
        return Arrays.asList(PaintingStyle.TRANSPARENT, PaintingStyle.WHITE, PaintingStyle.BLACK);
    }

    /**
     * Helper to read a color, it can also be the name of a dye
     * @return the color, -1 if it is not valid
     */
    private static int parseTint(String value) {
        if (value.equalsIgnoreCase(NONE)) return Coloring.NO_TINT;
        Dye dye = find(Dye.values(), value);
        return dye != null ? dye.color() : Coloring.parseTint(value);
    }

    // ---------- Changes ----------

    /**
     * A helper function to find an image by the beginning of its hash
     */
    private Change parseImage(CommandUser user, String value) {
        // 1. Everyone only finds pictures that they could also choose in the gallery
        boolean moderator = user.hasPermission(Permission.MODERATE);
        List<GalleryEntry> entries = server.gallery().all().stream()
                .filter(entry -> entry.isPublic() || moderator || entry.owner().equals(user.id())).toList();
        String hash = ServerCommands.findHash(user, entries.stream().map(entry -> entry.artwork().hash()), value);
        if (hash == null) return null;

        // 2. Several players could have uploaded the same image, prefer one that everyone can see
        GalleryEntry entry = entries.stream().filter(other -> other.artwork().hash().equals(hash))
                .min((a, b) -> Boolean.compare(b.isPublic(), a.isPublic())).orElseThrow(IllegalStateException::new);
        return painting -> {
            PaintingData data = painting.state().data();
            PaintingData pictured = data.withPicture(entry);
            // A blank painting gets the suggested size, all others stay about as large as they are
            PaintingStyle style = data.artwork().isBlank() ? data.style().withSize(entry.width(), entry.height()) : fitted(pictured, data.style());
            return change(painting, pictured.withStyle(style));
        };
    }

    /**
     * Helper to read the width and optionally the height, a single number is used for both
     */
    private Change parseSize(String value) {
        int[] size = parseNumbers(value, 1, 2, 1, PaintingStyle.MAX_SIZE);
        if (size == null) return null;
        return style(data -> fitted(data, data.style().withSize(size[0], size[size.length - 1])));
    }

    /**
     * Helper to give a painting the shape of its image if it has to have it, as in the menu. Its longer side stays the same
     */
    private static PaintingStyle fitted(PaintingData data, PaintingStyle style) {
        boolean fits = style.alignment() == PaintingStyle.Alignment.FIT && !data.artwork().isBlank();
        return fits ? style.fittedTo(data.artwork(), Math.max(style.width(), style.height())) : style;
    }

    /**
     * Helper to read an angle, only quarter turns are possible
     */
    private Change parseRotation(String value) {
        int[] angle = parseNumbers(value, 1, 1, 0, 270);
        if (angle == null || angle[0] % 90 != 0) return null;
        return style(data -> fitted(data, data.style().withRotation(angle[0] / 90)));
    }

    /**
     * Helper to read the exact position
     */
    private Change parseOffset(String value) {
        int[] offset = parseNumbers(value, 2, 2, -PaintingStyle.MAX_OFFSET, PaintingStyle.MAX_OFFSET);
        if (offset == null) return null;
        return painting -> {
            PaintingStyle style = painting.state().style();
            if (style.offsetX() == offset[0] && style.offsetY() == offset[1]) return "unchanged";
            // Somebody who chooses the exact position does not want another one
            return PaintingServer.place(painting, painting.state(), offset[0], offset[1], 0, true);
        };
    }

    /**
     * Helper to read how the painting glows, which needs the upgrade
     */
    private Change parseGlow(String value) {
        PaintingStyle.Glow glow = find(PaintingStyle.Glow.values(), value);
        // The menu does not offer the other one yet
        if (glow == null || glow == PaintingStyle.Glow.LIGHT) return null;
        return painting -> {
            PaintingData data = painting.state().data();
            if (glow != PaintingStyle.Glow.OFF && !data.has(PaintingData.Upgrade.GLOWING)) return "glowing_needed";
            return change(painting, data.withStyle(data.style().withGlow(glow)));
        };
    }

    /**
     * A helper function to read the position of the window in percent, and optionally its zoom
     */
    private Change parseCrop(String value) {
        int[] numbers = parseNumbers(value, 2, 3, 0, CropWindow.MAX_ZOOM);
        if (numbers == null || numbers[0] > 100 || numbers[1] > 100) return null;
        if (numbers.length == 3 && numbers[2] < CropWindow.MIN_ZOOM) return null;
        return style(data -> {
            CropWindow window = data.style().window().withCenter(numbers[0] / 100.0, numbers[1] / 100.0);
            return data.style().withWindow(numbers.length == 3 ? window.withZoom(numbers[2]) : window);
        });
    }

    /**
     * Helper to change only the colors of a painting
     */
    private Change coloring(UnaryOperator<Coloring> change) {
        return style(data -> data.style().withColoring(change.apply(data.style().coloring())));
    }

    /**
     * Helper to change only the style of a painting
     */
    private Change style(StyleChange change) {
        return painting -> {
            PaintingData data = painting.state().data();
            return change(painting, data.withStyle(change.apply(data)));
        };
    }

    /**
     * A helper function to change a painting, it is moved a bit if there is not enough space
     * @return the name of the error, null if it worked
     */
    private static String change(WorldPainting painting, PaintingData data) {
        if (data.equals(painting.state().data())) return "unchanged";

        PaintingStyle style = painting.state().style();
        return PaintingServer.place(painting, painting.state().withData(data), style.offsetX(), style.offsetY(),
                Config.server().maxAvoidBlocks * PaintingStyle.STEPS, true);
    }

    // ---------- Suggestions ----------

    /**
     * Get suggestions for the last word, see `run`
     */
    List<String> suggest(CommandUser user, String text) {
        String[] words = CommandText.words(text);
        String last = words[words.length - 1];
        if (words.length == 1) return CommandText.matching(Arrays.stream(Option.values()).map(Option::command), last);

        Option option = Option.find(words[0]);
        // Only numbers have a second value
        if (option == null || words.length > 2) return Collections.emptyList();
        return CommandText.matching(values(user, option), last);
    }

    /**
     * A helper function to get the values that are worth a suggestion
     */
    private Stream<String> values(CommandUser user, Option option) {
        return switch (option) {
            case IMAGE -> {
                boolean moderator = user.hasPermission(Permission.MODERATE);
                yield server.gallery().all().stream().filter(entry -> entry.isPublic() || moderator || entry.owner().equals(user.id()))
                        .map(entry -> entry.artwork().hash().substring(0, ServerCommands.SHORT_HASH));
            }
            case ALIGNMENT -> names(PaintingStyle.Alignment.values());
            case ROTATION -> Stream.of("0", "90", "180", "270");
            case MIRROR -> names(PaintingStyle.Mirroring.values());
            case FRAME -> Stream.concat(Stream.of(NONE), server.platform().blocks().stream());
            case BACKGROUND -> Stream.concat(colors().stream(), server.platform().blocks().stream());
            case GLOW -> names(PaintingStyle.Glow.OFF, PaintingStyle.Glow.IMAGE);
            case FLAT, TWO_SIDED, LOCKED -> Stream.of("true", "false");
            case FILTER -> names(PaintingStyle.Filter.values());
            case TINT -> {
                List<String> tints = new ArrayList<>(Collections.singletonList(NONE));
                Arrays.stream(Dye.values()).forEach(dye -> tints.add(dye.id()));
                yield tints.stream();
            }
            case SIZE, OFFSET, CROP, BRIGHTNESS, OPACITY, PAGE -> Stream.empty();
        };
    }

    @SafeVarargs
    private static <E extends Enum<E>> Stream<String> names(E... options) {
        return Arrays.stream(options).map(option -> option.name().toLowerCase(Locale.ROOT));
    }
}
