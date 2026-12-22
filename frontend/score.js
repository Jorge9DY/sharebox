// Pure scoreboard logic: no DOM and no network, so it can be unit-tested with "node --test".

/** With this many stars or fewer left to overtake the player above, the scoreboard switches to "close". */
export const CLOSE_THRESHOLD = 6;

/**
 * Where a player stands in a ranking already sorted by position (as the API returns it).
 * Returns null if the player is not in the list.
 *
 * phase: 'leader' (first place), 'close' (about to overtake) or 'chasing'.
 * gap:   for the leader, the advantage over the second player (null when alone);
 *        for everyone else, the stars needed to overtake the rival. One more than the difference:
 *        with the same score the API keeps the previous order, so a tie does not overtake.
 */
export function standing(ranking, userId) {
  const index = ranking.findIndex((entry) => entry.user.id === userId);
  if (index === -1) return null;

  const me = ranking[index];
  if (index === 0) {
    const second = ranking[1] ?? null;
    return { me, rival: second, gap: second ? me.totalScore - second.totalScore : null, phase: 'leader' };
  }
  const above = ranking[index - 1];
  const gap = above.totalScore - me.totalScore + 1;
  return { me, rival: above, gap, phase: gap <= CLOSE_THRESHOLD ? 'close' : 'chasing' };
}

/** Share (0-100) of the leader's score, used for the bar lengths. */
export function percentOf(score, best) {
  return best > 0 ? Math.round((score / best) * 100) : 0;
}

/** Stars a post has earned for its author. avgRating is an exact average, so rounding recovers the integer sum. */
export function postStars(post) {
  return Math.round(post.avgRating * post.ratingCount);
}
