package models;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Previous/next navigation between the pages of a hashtag search.
 *
 * <p>Mastodon pages backwards in time with {@code max_id}: the next (older) page starts below the
 * last post of the current page. To go back, the application remembers the {@code max_id} of the
 * pages already visited in a comma-separated <em>trail</em> carried in the URL. The first page
 * has an empty {@code max_id} and is never in the trail. For example, on page 3 the current
 * pointer is {@code B} and the trail is {@code A} (the pointer of page 2).
 *
 * <p>Going back re-opens a page that is already cached, so Mastodon is not queried again, and the
 * browser's own back button keeps working because every page has its own URL.
 *
 * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "There is no option to go to
 * the previous page; when I push Load More it shows the next 40", then reviewed by the author.
 *
 * @author Saqlain Tahir
 */
public final class PageNavigation {

    private static final String SEPARATOR = ",";

    private final String currentMaxId;
    private final List<String> trail;
    private final String nextMaxId;

    /**
     * Creates the navigation of a page.
     *
     * @param currentMaxId the pointer of the current page, empty for the first page
     * @param trail        the pointers of the earlier pages after the first, oldest last
     * @param nextMaxId    the pointer of the next page, empty if there is none
     * @author Saqlain Tahir
     */
    private PageNavigation(String currentMaxId, List<String> trail, String nextMaxId) {
        this.currentMaxId = currentMaxId;
        this.trail = List.copyOf(trail);
        this.nextMaxId = nextMaxId;
    }

    /**
     * Builds the navigation of a page from the request parameters. {@code null} values are treated
     * as empty, and blank entries of the trail are ignored. On the first page the trail is ignored.
     *
     * @param currentMaxId the {@code maxId} of the current page, empty for the first page
     * @param trail        the comma-separated {@code maxId}s of the earlier pages after the first
     * @param nextMaxId    the {@code maxId} of the next page, empty if there is none
     * @return the navigation
     * @author Saqlain Tahir
     */
    public static PageNavigation of(String currentMaxId, String trail, String nextMaxId) {
        String current = Objects.toString(currentMaxId, "").trim();
        List<String> earlier = current.isEmpty()
                ? List.of()
                : Arrays.stream(Objects.toString(trail, "").split(SEPARATOR))
                        .map(String::trim)
                        .filter(pointer -> !pointer.isEmpty())
                        .collect(Collectors.toList());
        return new PageNavigation(current, earlier, Objects.toString(nextMaxId, "").trim());
    }

    /**
     * Navigation of a page without results (start page and error pages): page 1, no links.
     *
     * @return the navigation of an empty first page
     * @author Saqlain Tahir
     */
    public static PageNavigation none() {
        return of("", "", "");
    }

    /**
     * Returns the number of the current page, starting at 1.
     *
     * @return the page number
     * @author Saqlain Tahir
     */
    public int pageNumber() {
        return currentMaxId.isEmpty() ? 1 : trail.size() + 2;
    }

    /**
     * Tells whether there is a previous page, i.e. the current page is not the first.
     *
     * @return {@code true} if there is a previous page
     * @author Saqlain Tahir
     */
    public boolean hasPrevious() {
        return !currentMaxId.isEmpty();
    }

    /**
     * Returns the {@code maxId} of the previous page: the last pointer of the trail, or empty when
     * the previous page is the first.
     *
     * @return the pointer of the previous page
     * @author Saqlain Tahir
     */
    public String previousMaxId() {
        return trail.isEmpty() ? "" : trail.get(trail.size() - 1);
    }

    /**
     * Returns the trail to use on the previous page: the current trail without its last pointer.
     *
     * @return the comma-separated trail of the previous page
     * @author Saqlain Tahir
     */
    public String previousTrail() {
        return trail.isEmpty() ? "" : String.join(SEPARATOR, trail.subList(0, trail.size() - 1));
    }

    /**
     * Tells whether there is a next (older) page.
     *
     * @return {@code true} if there is a next page
     * @author Saqlain Tahir
     */
    public boolean hasNext() {
        return !nextMaxId.isEmpty();
    }

    /**
     * Returns the {@code maxId} of the next page.
     *
     * @return the pointer of the next page, empty if there is none
     * @author Saqlain Tahir
     */
    public String nextMaxId() {
        return nextMaxId;
    }

    /**
     * Returns the trail to use on the next page: the current trail followed by the current pointer
     * (the first page, having no pointer, adds nothing).
     *
     * @return the comma-separated trail of the next page
     * @author Saqlain Tahir
     */
    public String nextTrail() {
        List<String> next = new ArrayList<>(trail);
        if (!currentMaxId.isEmpty()) {
            next.add(currentMaxId);
        }
        return String.join(SEPARATOR, next);
    }
}
