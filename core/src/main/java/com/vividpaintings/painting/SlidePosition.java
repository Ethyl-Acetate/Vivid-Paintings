// `SlidePosition.java`: How far a slideshow in the world has come
package com.vividpaintings.painting;

/**
 * Everything that the clients need to know from the server to find the visible image
 * @param step  How often the image changed since the first one. In the mode `SIGNAL` it is the number of the image
 * @param since When the timer started to count from this step, as the age of the world in ticks.
 *              Timers that nobody touched all start at 0, so the same slideshows always show the same image
 */
public record SlidePosition(int step, long since) {
    // Where every slideshow starts
    public static final SlidePosition START = new SlidePosition(0, 0);
}
