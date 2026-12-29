package com.oneuibook.prism;

/**
 * Every adjustable figure of the Recap in one place: what counts as a play, how the listening age is worked out,
 * which winter belongs to a year, and how long each card stays. Only the Recap reads these; the rest of the app keeps
 * {@link Listen.Event#counted()} (30 seconds or half the song), so changing a value here moves nothing else.
 * Values marked "proposed" have not been settled yet.
 */
final class RecapRules {
    private RecapRules() {}

    // ------------------------------------------------------------------ what counts as a play

    /** A song must be longer than this for its plays to count (60 s itself does not). */
    static long minSongMs = 60_000L;
    /** ... and one play must have been heard for at least this long. Two short plays are never added together. */
    static long minHeardMs = 60_000L;

    /**
     * How many plays a row is worth in the Recap: 1 or 0 for an exact record. A song whose length is not known is left
     * out of the count (its time still counts). Older monthly counts cannot be checked and stay as they are, marked as
     * estimates.
     */
    static int plays(RecapStats.Row r) {
        long len = r.len > 0 ? r.len : r.dur;
        if (!r.exact) return len > 0 && len <= minSongMs ? 0 : r.plays;
        return counts(len, r.ms) ? 1 : 0;
    }

    static boolean counts(long songMs, long heardMs) { return songMs > minSongMs && heardMs >= minHeardMs; }

    // ------------------------------------------------------------------ listening age (proposed)

    /** The listener is taken to have been this old in the middle year of their songs. */
    static int ageBase = 18;
    /** How many release years in a row are looked at together. */
    static int ageWindow = 3;
    /** At least this share of the listening time needs a known release year, and at least this much time. */
    static float ageMinKnown = 0.2f;
    static long ageMinMs = 30 * 60_000L;

    // ------------------------------------------------------------------ the other personal cards (proposed)

    /** The year's four seasons take the winter that ended in that year (Dec of the year before to Feb); false: the one that began in it. */
    static boolean yearWinterEndsInYear = true;
    /** "Climbed the charts": looked for among this season's first so many songs, up by at least so many places. */
    static int climberTop = 10, climberMinRise = 3;
    /** "Hooked the fastest": plays within this long of the first one, and how many it takes to be worth a card. */
    static long firstDayMs = 86_400_000L;
    static int firstDayMinPlays = 2;
    /** The records must reach back this long before a discovery for the "what was I doing until now" joke. */
    static long discoveryLeadMs = 30L * 86_400_000L;
    /** An artist found this year needs at least this much time to be the discovery of the year. */
    static long discoveryMinMs = 30 * 60_000L;
    /** Genres drawn as bands of their own in the history; the rest is "other". */
    static int historyGenres = 3;
    /** The history needs this many months with a known genre, and this share of the time with one. */
    static int historyMinMonths = 3;
    static float historyMinKnown = 0.2f;

    /** Substitutes for a card that has too little to go on: the shortest streak and the least time worth showing. */
    static int fillStreakDays = 3;
    static long fillMinMs = 60 * 60_000L;
    /** The drawn cards: plays in a row, countries, and skips it takes to be worth one; how long ago a single play must be to say "never again". */
    static int repeatMin = 3, countriesMin = 3, skippedMin = 3;
    static long onceLeadMs = 14L * 86_400_000L;

    // ------------------------------------------------------------------ timing (ms)

    static long normalMs = 6000, doodleMs = 6000, topSongMs = 7000, firstDayCardMs = 7000, seasonsMs = 8000,
            historyMs = 9000, rivalsMs = 10000;
    /** The doodle cards: the joke leaves, then the result comes, as fractions of the card's length. */
    static float jokeOut = 0.435f, jokeOutLen = 0.073f, resultIn = 0.505f, resultInLen = 0.105f;
}
