// `GallerySearch.java`: What a player wants to see in the gallery
package com.vividpaintings.painting;

import com.vividpaintings.data.Schema;
import com.vividpaintings.data.Type;

/**
 * Describes a search in the gallery
 * @param query Text to find in the name, the uploader or the tags, empty to find everything
 * @param tab   Where to search
 * @param sort  The order of the results
 * @param tag   A tag that all results need, empty if it is not important
 */
public record GallerySearch(String query, Tab tab, Sort sort, String tag) {
    // The maximum length of a search text
    public static final int MAX_QUERY = 64;

    // Finds everything, the newest pictures first
    public static final GallerySearch DEFAULT = new GallerySearch("", Tab.ALL, Sort.NEWEST, "");

    // How a search is sent to the server
    public static final Schema<GallerySearch> SCHEMA = Schema.<GallerySearch>builder()
            .require("query", Type.name(MAX_QUERY), GallerySearch::query)
            .require("tab", Type.choice(Tab.class), GallerySearch::tab)
            .require("sort", Type.choice(Sort.class), GallerySearch::sort)
            .require("tag", Type.name(GalleryEntry.MAX_TAG), GallerySearch::tag)
            .build(v -> new GallerySearch(v.next(), v.next(), v.next(), v.next()));

    public enum Tab {
        ALL,
        MINE, // Uploaded by the player
        FAVORITES,
        RECENT // Put on a painting by the player
    }

    public enum Sort {
        NEWEST, // The last upload first. For favorites and recently used pictures it is the last one that was added
        NAME,
        UPLOADER
    }

    /**
     * Get the same search with another text
     */
    public GallerySearch withQuery(String value) {
        return new GallerySearch(value, tab, sort, tag);
    }

    /**
     * Get the same search in another part of the gallery
     */
    public GallerySearch withTab(Tab value) {
        return new GallerySearch(query, value, sort, tag);
    }

    /**
     * Get the same search in another order
     */
    public GallerySearch withSort(Sort value) {
        return new GallerySearch(query, tab, value, tag);
    }

    /**
     * Get the same search with another tag, empty for all pictures
     */
    public GallerySearch withTag(String value) {
        return new GallerySearch(query, tab, sort, value);
    }

    /**
     * Check whether every picture of the tab is a result
     */
    public boolean findsEverything() {
        return query.trim().isEmpty() && tag.isEmpty();
    }
}
