// `ImageReport.java`: The complaint of a player about a picture of the gallery
package com.vividpaintings.painting;

import com.vividpaintings.data.Names;
import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

import java.util.UUID;

/**
 * Describes a report
 * @param reporter     UUID of the player who reported the picture
 * @param reporterName Name of that player at this time
 * @param reason       What is wrong with the picture, written by the player
 * @param created      When it was reported, in milliseconds
 */
public record ImageReport(UUID reporter, String reporterName, String reason, long created) {
    // The maximum length of a reason
    public static final int MAX_REASON = 200;

    // How a report is saved and sent
    public static final Schema<ImageReport> SCHEMA = Schema.<ImageReport>builder()
            .require("Reporter", Type.uuid(), ImageReport::reporter)
            .add("ReporterName", Type.name(Names.MAX_PLAYER), "?", ImageReport::reporterName)
            .add("Reason", Type.name(MAX_REASON), "", ImageReport::reason)
            .add("Created", Type.longInteger(0, Long.MAX_VALUE), 0L, ImageReport::created)
            .build(v -> new ImageReport(v.next(), v.next(), v.next(), v.next()));
}
