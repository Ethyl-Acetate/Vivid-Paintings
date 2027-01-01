// `DataFormat.java`: The version of everything that is saved, so later versions of this mod can still read it
package com.vividpaintings.data;

public final class DataFormat {
    // Has to be increased when the meaning of saved data changes.
    // This is not needed for new values, as they get their default when they are missing
    public static final int VERSION = 1;

    private static final String KEY = "Format";

    private DataFormat() {
    }

    /**
     * Add the version to data that is going to be saved
     */
    public static Tree mark(Tree tree) {
        return tree.put(KEY, VERSION);
    }

    /**
     * Get the version that saved some data
     * @return the version, 0 if it is unknown
     */
    public static int versionOf(Tree tree) {
        return tree.get(KEY) instanceof Number number ? number.intValue() : 0;
    }

    /**
     * Convert saved data to the current version
     */
    public static Tree upgrade(Tree tree) {
        // There is only one version so far, later ones have to change old data here
        return tree;
    }
}
