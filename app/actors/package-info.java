/**
 * Pekko Typed actors of the reactive (Delivery 2) version of MAWA.
 *
 * <p><b>Conventions</b>, so that every actor of the team plugs into the same flow:
 * <ul>
 *   <li>Each actor is a final class with a private constructor, a static {@code create(...)} factory
 *       returning its {@code Behavior}, and a nested {@code Command} interface for the messages it
 *       accepts.</li>
 *   <li>Messages are immutable Java records nested in the actor class. Lists are copied with
 *       {@code List.copyOf} so a sender cannot change a message after sending it.</li>
 *   <li>A request carries the {@code ActorRef} to reply to, named {@code replyTo}; the reply is
 *       another record of the same actor (for example
 *       {@link actors.WordStatsActor.ComputeWordStats} is answered with
 *       {@link actors.WordStatsActor.WordStatsComputed}).</li>
 *   <li>Analysis actors are stateless and delegate the computation to the matching class of
 *       {@code services.analysis}, so the Delivery 1 logic and tests are reused unchanged.</li>
 *   <li>Calls to Mastodon go through the {@link actors.SupervisorActor}, which owns a supervised
 *       {@link actors.MastodonFetchActor}; other actors never call Mastodon directly.</li>
 * </ul>
 *
 * <p>GenAI disclosure: generated with GenAI (Claude) from the Delivery 2 task split, then reviewed
 * by the author.
 *
 * @author Saqlain Tahir
 */
package actors;
