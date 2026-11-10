package models;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Unit tests of {@link PageNavigation}. Equivalence classes: the first page (with and without a
 * next page, with a stray trail), the second page (empty trail), a later page (non-empty trail),
 * the last page (no next pointer), {@code null} parameters, and blank or padded trail entries.
 *
 * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "There is no option to go to
 * the previous page; when I push Load More it shows the next 40", then reviewed by the author.
 *
 * @author Saqlain Tahir
 */
public class PageNavigationTest {

    /**
     * The first page has no previous page; its next page starts the trail empty.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void firstPage() {
        PageNavigation nav = PageNavigation.of("", "", "A");
        assertEquals(1, nav.pageNumber());
        assertFalse(nav.hasPrevious());
        assertTrue(nav.hasNext());
        assertEquals("A", nav.nextMaxId());
        assertEquals("", nav.nextTrail());
    }

    /**
     * On the first page a trail (from a hand-edited URL) is ignored.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void firstPageIgnoresTrail() {
        PageNavigation nav = PageNavigation.of("", "X,Y", "A");
        assertEquals(1, nav.pageNumber());
        assertEquals("", nav.nextTrail());
    }

    /**
     * The second page goes back to the first page and adds its own pointer to the next trail.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void secondPage() {
        PageNavigation nav = PageNavigation.of("A", "", "B");
        assertEquals(2, nav.pageNumber());
        assertTrue(nav.hasPrevious());
        assertEquals("", nav.previousMaxId());
        assertEquals("", nav.previousTrail());
        assertEquals("B", nav.nextMaxId());
        assertEquals("A", nav.nextTrail());
    }

    /**
     * A later page goes back to the last pointer of the trail, with the trail shortened by one.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void laterPage() {
        PageNavigation nav = PageNavigation.of("C", "A,B", "D");
        assertEquals(4, nav.pageNumber());
        assertEquals("B", nav.previousMaxId());
        assertEquals("A", nav.previousTrail());
        assertEquals("A,B,C", nav.nextTrail());
    }

    /**
     * The last page has no next page.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void lastPage() {
        PageNavigation nav = PageNavigation.of("A", "", "");
        assertTrue(nav.hasPrevious());
        assertFalse(nav.hasNext());
        assertEquals("", nav.nextMaxId());
    }

    /**
     * {@code null} parameters are treated as empty, which is the page without navigation.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void nullParametersAreEmpty() {
        PageNavigation nav = PageNavigation.of(null, null, null);
        assertEquals(1, nav.pageNumber());
        assertFalse(nav.hasPrevious());
        assertFalse(nav.hasNext());
        PageNavigation none = PageNavigation.none();
        assertEquals(1, none.pageNumber());
        assertFalse(none.hasPrevious());
        assertFalse(none.hasNext());
    }

    /**
     * Pointers are trimmed, blank trail entries are ignored, and a {@code null} trail on a later
     * page means the previous page is the first.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void trailIsCleaned() {
        PageNavigation nav = PageNavigation.of(" C ", " A , ,B,", " D ");
        assertEquals(4, nav.pageNumber());
        assertEquals("B", nav.previousMaxId());
        assertEquals("A,B,C", nav.nextTrail());
        assertEquals("D", nav.nextMaxId());
        assertEquals("", PageNavigation.of("A", null, "").previousMaxId());
    }
}
