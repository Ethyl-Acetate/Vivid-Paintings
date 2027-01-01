// `PaintingData.java`: The content of a painting, which is the same whether it hangs on a wall or is an item
package com.vividpaintings.painting;

import com.vividpaintings.data.Names;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

import java.util.Collections;
import java.util.Set;
import java.util.UUID;

/**
 * Some values are already part of the format but are not used yet, they are marked with (*)
 * @param artwork   The image
 * @param style     The look, the only part that players can change freely
 * @param upgrades  Abilities that were added by crafting (*)
 * @param owner     UUID of the player who placed it, `NOBODY` if unknown (*)
 * @param ownerName Name of that player at that time (*)
 */
public record PaintingData(Artwork artwork, PaintingStyle style, Set<Upgrade> upgrades, UUID owner, String ownerName) {
    // The owner of a painting that was placed before owners were recorded
    public static final UUID NOBODY = new UUID(0, 0);

    public static final PaintingData DEFAULT = new PaintingData(Artwork.BLANK, PaintingStyle.DEFAULT, Collections.emptySet(), NOBODY, "");

    public static final Schema<PaintingData> SCHEMA = Schema.<PaintingData>builder()
            .add("Artwork", Artwork.SCHEMA, DEFAULT.artwork, PaintingData::artwork)
            .add("Style", PaintingStyle.SCHEMA, DEFAULT.style, PaintingData::style)
            .add("Upgrades", Type.choices(Upgrade.class), DEFAULT.upgrades, PaintingData::upgrades)
            .add("Owner", Type.uuid(), DEFAULT.owner, PaintingData::owner)
            .add("OwnerName", Type.name(Names.MAX_PLAYER), DEFAULT.ownerName, PaintingData::ownerName)
            .build(v -> new PaintingData(v.next(), v.next(), v.next(), v.next(), v.next()));

    public enum Upgrade {
        STURDY, // Can not be broken by explosions and projectiles
        GLOWING, // Allows the style to glow
        SLIDESHOW // Can show several images
    }

    public PaintingData withArtwork(Artwork value) {
        return new PaintingData(value, style, upgrades, owner, ownerName);
    }

    public PaintingData withStyle(PaintingStyle value) {
        return new PaintingData(artwork, value, upgrades, owner, ownerName);
    }
}
