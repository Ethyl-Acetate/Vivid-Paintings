// `PaintingData.java`: The content of a painting, which is the same whether it hangs on a wall or is an item
package com.vividpaintings.painting;

import com.vividpaintings.data.DataFormat;
import com.vividpaintings.data.Names;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Tree;
import com.vividpaintings.data.Type;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Describes the content of a painting
 * @param artwork      The image
 * @param uploader     UUID of the player who uploaded the image, `NOBODY` if it is unknown.
 *                     Others need it to hide all images of this player
 * @param uploaderName Name of that player at the time of the upload
 * @param style        The look, the only part that players can change freely
 * @param upgrades     Abilities that were added by crafting
 * @param owner        UUID of the player who placed it, `NOBODY` for items and if it is unknown
 * @param ownerName    Name of that player at that time
 */
public record PaintingData(Artwork artwork, UUID uploader, String uploaderName, PaintingStyle style, Set<Upgrade> upgrades,
                           UUID owner, String ownerName) {
    // The owner of an item, and of a painting that was not placed by a player
    public static final UUID NOBODY = new UUID(0, 0);

    // A blank painting without an owner
    public static final PaintingData DEFAULT = new PaintingData(Artwork.BLANK, NOBODY, "", PaintingStyle.DEFAULT, Collections.emptySet(), NOBODY, "");

    public static final Schema<PaintingData> SCHEMA = Schema.<PaintingData>builder()
            .add("Artwork", Artwork.SCHEMA, DEFAULT.artwork, PaintingData::artwork)
            .add("Uploader", Type.uuid(), DEFAULT.uploader, PaintingData::uploader)
            .add("UploaderName", Type.name(Names.MAX_PLAYER), DEFAULT.uploaderName, PaintingData::uploaderName)
            .add("Style", PaintingStyle.SCHEMA, DEFAULT.style, PaintingData::style)
            .add("Upgrades", Type.choices(Upgrade.class), DEFAULT.upgrades, PaintingData::upgrades)
            .add("Owner", Type.uuid(), DEFAULT.owner, PaintingData::owner)
            .add("OwnerName", Type.name(Names.MAX_PLAYER), DEFAULT.ownerName, PaintingData::ownerName)
            .build(v -> new PaintingData(v.next(), v.next(), v.next(), v.next(), v.next(), v.next(), v.next()));

    public enum Upgrade {
        STURDY, // Can not be broken by explosions and projectiles
        GLOWING, // Allows the style to glow
        SLIDESHOW // Can show several images
    }

    /**
     * Constructor
     * <br>Removes everything from the style that needs a missing upgrade, so there is no way around the upgrades
     */
    public PaintingData {
        if (style.glow() != PaintingStyle.Glow.OFF && !upgrades.contains(Upgrade.GLOWING)) {
            style = style.withGlow(PaintingStyle.Glow.OFF);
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
     * Create a copy with another image whose uploader is unknown
     */
    public PaintingData withArtwork(Artwork value) {
        return new PaintingData(value, NOBODY, "", style, upgrades, owner, ownerName);
    }

    /**
     * Create a copy that shows a picture of the gallery
     */
    public PaintingData withPicture(GalleryEntry entry) {
        return new PaintingData(entry.artwork(), entry.owner(), entry.ownerName(), style, upgrades, owner, ownerName);
    }

    public PaintingData withStyle(PaintingStyle value) {
        return new PaintingData(artwork, uploader, uploaderName, value, upgrades, owner, ownerName);
    }

    /**
     * Create a copy with one more upgrade
     */
    public PaintingData withUpgrade(Upgrade upgrade) {
        Set<Upgrade> changed = EnumSet.of(upgrade);
        changed.addAll(upgrades);
        return new PaintingData(artwork, uploader, uploaderName, style, Collections.unmodifiableSet(changed), owner, ownerName);
    }

    /**
     * Create a copy that belongs to someone else
     */
    public PaintingData withOwner(UUID newOwner, String newName) {
        return new PaintingData(artwork, uploader, uploaderName, style, upgrades, newOwner, Names.clean(newName, Names.MAX_PLAYER));
    }

    /**
     * Show the same as another painting, but keep the own position, owner and upgrades
     */
    public PaintingData withContentOf(PaintingData other) {
        PaintingStyle copy = other.style.withOffset(style.offsetX(), style.offsetY());
        return new PaintingData(other.artwork, other.uploader, other.uploaderName, copy, upgrades, owner, ownerName);
    }

    /**
     * Get what is left after taking the painting off the wall. The owner and the position only matter while it hangs there
     * @param keepContent Whether to keep the image and the style, upgrades are always kept
     */
    public PaintingData asItem(boolean keepContent) {
        PaintingData source = keepContent ? this : DEFAULT;
        return new PaintingData(source.artwork, source.uploader, source.uploaderName, source.style.withOffset(0, 0), upgrades, NOBODY, "");
    }
}
