// `PaintingData.java`: The content of a painting, which is the same whether it hangs on a wall or is an item
package com.vividpaintings.painting;

import com.vividpaintings.data.DataFormat;
import com.vividpaintings.data.Names;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Tree;
import com.vividpaintings.data.Type;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Describes the content of a painting
 * @param artwork      The image, the first one of a slideshow. Only this one has an influence on the shape of the painting
 * @param uploader     UUID of the player who uploaded the image, `NOBODY` if it is unknown.
 *                     Others need it to hide all images of this player
 * @param uploaderName Name of that player at the time of the upload
 * @param imageName    The name that the picture had in the gallery when it was chosen, empty if it is unknown
 * @param style        The look, the only part that players can change freely
 * @param upgrades     Abilities that were added by crafting
 * @param slideshow    More images that are shown one after another
 * @param owner        UUID of the player who placed it, `NOBODY` for items and if it is unknown
 * @param ownerName    Name of that player at that time
 * @param locked       Whether nobody can change it until it is unlocked with a wand, items are never locked
 */
public record PaintingData(Artwork artwork, UUID uploader, String uploaderName, String imageName, PaintingStyle style, Set<Upgrade> upgrades,
                           Slideshow slideshow, UUID owner, String ownerName, boolean locked) {
    // The owner of an item, and of a painting that was not placed by a player
    public static final UUID NOBODY = Slide.NOBODY;

    // A blank painting without an owner
    public static final PaintingData DEFAULT = new PaintingData(Artwork.BLANK, NOBODY, "", "", PaintingStyle.DEFAULT, Collections.emptySet(),
            Slideshow.NONE, NOBODY, "", false);

    public static final Schema<PaintingData> SCHEMA = Schema.<PaintingData>builder()
            .add("Artwork", Artwork.SCHEMA, DEFAULT.artwork, PaintingData::artwork)
            .add("Uploader", Type.uuid(), DEFAULT.uploader, PaintingData::uploader)
            .add("UploaderName", Type.name(Names.MAX_PLAYER), DEFAULT.uploaderName, PaintingData::uploaderName)
            .add("ImageName", Type.name(GalleryEntry.MAX_NAME), DEFAULT.imageName, PaintingData::imageName)
            .add("Style", PaintingStyle.SCHEMA, DEFAULT.style, PaintingData::style)
            .add("Upgrades", Type.choices(Upgrade.class), DEFAULT.upgrades, PaintingData::upgrades)
            .add("Slideshow", Slideshow.SCHEMA, DEFAULT.slideshow, PaintingData::slideshow)
            .add("Owner", Type.uuid(), DEFAULT.owner, PaintingData::owner)
            .add("OwnerName", Type.name(Names.MAX_PLAYER), DEFAULT.ownerName, PaintingData::ownerName)
            .add("Locked", Type.bool(), DEFAULT.locked, PaintingData::locked)
            .build(v -> new PaintingData(v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next()));

    public enum Upgrade {
        STURDY, // Can not be broken by explosions and projectiles
        GLOWING, // Allows the style to glow
        SLIDESHOW // Can show several images
    }

    /**
     * Constructor
     * <br>Removes everything that needs a missing upgrade, so there is no way around the upgrades
     */
    public PaintingData {
        if (style.glow() != PaintingStyle.Glow.OFF && !upgrades.contains(Upgrade.GLOWING)) {
            style = style.withGlow(PaintingStyle.Glow.OFF);
        }
        // Without the first image there is also nothing that could follow
        if (!upgrades.contains(Upgrade.SLIDESHOW) || artwork.isBlank()) {
            slideshow = Slideshow.NONE;
        }
    }

    /**
     * Convert it for saving as a part of an item
     */
    public Tree save() {
        return DataFormat.mark(SCHEMA.save(this));
    }

    /**
     * Read the content of an item, missing or invalid values are replaced by their defaults
     */
    public static PaintingData load(Tree tree) {
        return SCHEMA.load(DataFormat.upgrade(tree));
    }

    /**
     * Check whether the painting has an upgrade
     */
    public boolean has(Upgrade upgrade) {
        return upgrades.contains(upgrade);
    }

    /**
     * Get the number of images, a blank painting has one that is blank
     */
    public int slideCount() {
        return slideshow.count();
    }

    /**
     * Get one of the images
     * @param index 0 for the first one, has to be smaller than `slideCount`
     */
    public Slide slide(int index) {
        return index == 0 ? new Slide(artwork, uploader, uploaderName, imageName) : slideshow.others().get(index - 1);
    }

    /**
     * Get all images, the first one is always the normal one of the painting
     */
    public List<Slide> slides() {
        List<Slide> slides = new ArrayList<>();
        slides.add(slide(0));
        slides.addAll(slideshow.others());
        return slides;
    }

    /**
     * Search for one of the images
     * @param hash The hash of the original file
     * @return     the image if found, null if not
     */
    public Slide findSlide(String hash) {
        return slides().stream().filter(slide -> !slide.artwork().isBlank() && slide.artwork().hash().equals(hash)).findFirst().orElse(null);
    }

    /**
     * Check whether a file belongs to any of the images, it does not matter which one is visible right now
     */
    public boolean uses(String file) {
        return artwork.uses(file) || slideshow.others().stream().anyMatch(slide -> slide.artwork().uses(file));
    }

    /**
     * Get the number that decides about the random order of a slideshow. It only depends on the images,
     * so the server and all clients know it, and it stays the same as long as nobody changes them
     */
    public long slideSeed() {
        long seed = artwork.hash().hashCode();
        for (Slide slide : slideshow.others()) {
            seed = 31 * seed + slide.artwork().hash().hashCode();
        }
        return seed;
    }

    /**
     * Find the image that is visible at a moment
     * @param position What the server knows about the slideshow
     * @param time     The age of the world in ticks
     * @param fastest  The shortest interval the server allows, in ticks
     */
    public int slideAt(SlidePosition position, long time, int fastest) {
        return slideshow.indexOf(slideshow.stepAt(position, time, fastest), slideSeed());
    }

    /**
     * Helper to create a copy that belongs to the same player
     */
    private PaintingData with(Slide first, PaintingStyle newStyle, Set<Upgrade> newUpgrades, Slideshow newSlideshow) {
        return new PaintingData(first.artwork(), first.uploader(), first.uploaderName(), first.name(), newStyle, newUpgrades, newSlideshow,
                owner, ownerName, locked);
    }

    /**
     * Create a copy with other images
     * @param slides   All images in their order, there has to be at least one
     * @param settings When to switch between them, its own images are ignored
     */
    public PaintingData withSlides(List<Slide> slides, Slideshow settings) {
        return with(slides.get(0), style, upgrades, settings.withOthers(slides.subList(1, slides.size())));
    }

    /**
     * Create a copy with another image, nothing else is known about it
     */
    public PaintingData withArtwork(Artwork value) {
        return with(new Slide(value, NOBODY, "", ""), style, upgrades, slideshow);
    }

    /**
     * Create a copy that shows a picture of the gallery, a slideshow starts with it and keeps the others
     */
    public PaintingData withPicture(GalleryEntry entry) {
        return with(Slide.of(entry), style, upgrades, slideshow);
    }

    public PaintingData withStyle(PaintingStyle value) {
        return with(slide(0), value, upgrades, slideshow);
    }

    /**
     * Create a copy with one more upgrade
     */
    public PaintingData withUpgrade(Upgrade upgrade) {
        Set<Upgrade> changed = EnumSet.of(upgrade);
        changed.addAll(upgrades);
        return with(slide(0), style, Collections.unmodifiableSet(changed), slideshow);
    }

    /**
     * Create a copy that belongs to someone else
     */
    public PaintingData withOwner(UUID newOwner, String newName) {
        return new PaintingData(artwork, uploader, uploaderName, imageName, style, upgrades, slideshow,
                newOwner, Names.clean(newName, Names.MAX_PLAYER), locked);
    }

    public PaintingData withLocked(boolean value) {
        return new PaintingData(artwork, uploader, uploaderName, imageName, style, upgrades, slideshow, owner, ownerName, value);
    }

    /**
     * Check whether `withContentOf` can copy all images of another painting, this needs the same upgrade
     */
    public boolean canCopy(PaintingData other) {
        return other.slideCount() == 1 || has(Upgrade.SLIDESHOW);
    }

    /**
     * Show the same as another painting, but keep the own position, owner and upgrades
     */
    public PaintingData withContentOf(PaintingData other) {
        return with(other.slide(0), other.style.withOffset(style.offsetX(), style.offsetY()), upgrades, other.slideshow);
    }

    /**
     * Look the same as another painting, but keep the own images and everything that `withContentOf` keeps
     */
    public PaintingData withStyleOf(PaintingData other) {
        PaintingStyle copy = other.style.withOffset(style.offsetX(), style.offsetY());
        // The other size only fits if both images have the same shape, so at least use the same longer side
        boolean sameShape = artwork.isBlank() || other.artwork.isBlank() ||
                            (long) artwork.width() * other.artwork.height() == (long) artwork.height() * other.artwork.width();
        if (copy.alignment() == PaintingStyle.Alignment.FIT && !sameShape) {
            copy = copy.fittedTo(artwork, Math.max(copy.width(), copy.height()));
        }
        return withStyle(copy);
    }

    /**
     * Get what is left after taking the painting off the wall. The owner, the position and the lock only matter while it hangs there
     * @param keepContent Whether to keep the images and the style, upgrades are always kept
     */
    public PaintingData asItem(boolean keepContent) {
        PaintingData source = keepContent ? this : DEFAULT;
        return DEFAULT.with(source.slide(0), source.style.withOffset(0, 0), upgrades, source.slideshow);
    }
}
