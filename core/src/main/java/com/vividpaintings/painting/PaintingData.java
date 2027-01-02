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
 * @param style        The look, the only part that players can change freely
 * @param upgrades     Abilities that were added by crafting
 * @param slideshow    More images that are shown one after another
 * @param owner        UUID of the player who placed it, `NOBODY` for items and if it is unknown
 * @param ownerName    Name of that player at that time
 */
public record PaintingData(Artwork artwork, UUID uploader, String uploaderName, PaintingStyle style, Set<Upgrade> upgrades,
                           Slideshow slideshow, UUID owner, String ownerName) {
    // The owner of an item, and of a painting that was not placed by a player
    public static final UUID NOBODY = Slide.NOBODY;

    // A blank painting without an owner
    public static final PaintingData DEFAULT = new PaintingData(Artwork.BLANK, NOBODY, "", PaintingStyle.DEFAULT, Collections.emptySet(),
            Slideshow.NONE, NOBODY, "");

    public static final Schema<PaintingData> SCHEMA = Schema.<PaintingData>builder()
            .add("Artwork", Artwork.SCHEMA, DEFAULT.artwork, PaintingData::artwork)
            .add("Uploader", Type.uuid(), DEFAULT.uploader, PaintingData::uploader)
            .add("UploaderName", Type.name(Names.MAX_PLAYER), DEFAULT.uploaderName, PaintingData::uploaderName)
            .add("Style", PaintingStyle.SCHEMA, DEFAULT.style, PaintingData::style)
            .add("Upgrades", Type.choices(Upgrade.class), DEFAULT.upgrades, PaintingData::upgrades)
            .add("Slideshow", Slideshow.SCHEMA, DEFAULT.slideshow, PaintingData::slideshow)
            .add("Owner", Type.uuid(), DEFAULT.owner, PaintingData::owner)
            .add("OwnerName", Type.name(Names.MAX_PLAYER), DEFAULT.ownerName, PaintingData::ownerName)
            .build(v -> new PaintingData(v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next()));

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
        return index == 0 ? new Slide(artwork, uploader, uploaderName) : slideshow.others().get(index - 1);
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
     * Create a copy with other images
     * @param slides   All images in their order, there has to be at least one
     * @param mode     What decides which one is visible
     * @param interval Ticks until the next one follows
     */
    public PaintingData withSlides(List<Slide> slides, Slideshow.Mode mode, int interval) {
        Slide first = slides.get(0);
        return new PaintingData(first.artwork(), first.uploader(), first.uploaderName(), style, upgrades,
                new Slideshow(slides.subList(1, slides.size()), mode, interval), owner, ownerName);
    }

    /**
     * Create a copy with another image whose uploader is unknown
     */
    public PaintingData withArtwork(Artwork value) {
        return new PaintingData(value, NOBODY, "", style, upgrades, slideshow, owner, ownerName);
    }

    /**
     * Create a copy that shows a picture of the gallery, a slideshow starts with it and keeps the others
     */
    public PaintingData withPicture(GalleryEntry entry) {
        return new PaintingData(entry.artwork(), entry.owner(), entry.ownerName(), style, upgrades, slideshow, owner, ownerName);
    }

    public PaintingData withStyle(PaintingStyle value) {
        return new PaintingData(artwork, uploader, uploaderName, value, upgrades, slideshow, owner, ownerName);
    }

    /**
     * Create a copy with one more upgrade
     */
    public PaintingData withUpgrade(Upgrade upgrade) {
        Set<Upgrade> changed = EnumSet.of(upgrade);
        changed.addAll(upgrades);
        return new PaintingData(artwork, uploader, uploaderName, style, Collections.unmodifiableSet(changed), slideshow, owner, ownerName);
    }

    /**
     * Create a copy that belongs to someone else
     */
    public PaintingData withOwner(UUID newOwner, String newName) {
        return new PaintingData(artwork, uploader, uploaderName, style, upgrades, slideshow, newOwner, Names.clean(newName, Names.MAX_PLAYER));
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
        PaintingStyle copy = other.style.withOffset(style.offsetX(), style.offsetY());
        return new PaintingData(other.artwork, other.uploader, other.uploaderName, copy, upgrades, other.slideshow, owner, ownerName);
    }

    /**
     * Get what is left after taking the painting off the wall. The owner and the position only matter while it hangs there
     * @param keepContent Whether to keep the images and the style, upgrades are always kept
     */
    public PaintingData asItem(boolean keepContent) {
        PaintingData source = keepContent ? this : DEFAULT;
        return new PaintingData(source.artwork, source.uploader, source.uploaderName, source.style.withOffset(0, 0), upgrades,
                source.slideshow, NOBODY, "");
    }
}
