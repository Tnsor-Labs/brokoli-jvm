package dev.brokoli.pipeline;

import java.time.Duration;
import java.util.regex.Pattern;

final class GoDurations {

    private static final Pattern SYNTAX = Pattern.compile(
            "[-+]?(0|(([0-9]+(\\.[0-9]*)?|\\.[0-9]+)(ns|us|\u00b5s|\u03bcs|ms|s|m|h))+)");
    private static final Pattern NONZERO_DIGIT = Pattern.compile("[1-9]");
    private static final int NANOS_PER_MILLI = 1_000_000;

    private GoDurations() {
    }

    static String of(String what, Duration duration) {
        if (duration.getNano() == 0) {
            return duration.getSeconds() + "s";
        }
        if (duration.getNano() % NANOS_PER_MILLI != 0) {
            throw new IllegalArgumentException("the " + what + " " + duration + " is not a whole number of"
                    + " milliseconds, which a wait's durations are written in");
        }
        return duration.toMillis() + "ms";
    }

    static void requireSyntax(String what, String duration) {
        if (!SYNTAX.matcher(duration).matches()) {
            throw new IllegalArgumentException("the " + what + " " + duration + " is not a Go duration such as 30s"
                    + " or 2h30m");
        }
    }

    static void requirePositive(String what, String duration) {
        requireSyntax(what, duration);
        if (duration.startsWith("-") || !NONZERO_DIGIT.matcher(duration).find()) {
            throw new IllegalArgumentException("the " + what + " " + duration + " is not a positive duration");
        }
    }
}
