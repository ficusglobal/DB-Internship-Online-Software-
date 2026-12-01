package internship_registration.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * A-Z ordering for every dropdown / filter list.
 */
public final class Alphabetical {

    private Alphabetical() {
    }

    /** Comparator by the given name, A-Z, "Other(s)" and empty names last. */
    public static <T> Comparator<T> by(Function<T, String> name) {
        return Comparator
                .comparing((T item) -> rank(name.apply(item)))
                .thenComparing(item -> key(name.apply(item)));
    }

    /** Returns a new list sorted A-Z by the given name (the input list is not changed). */
    public static <T> List<T> sort(Collection<T> items, Function<T, String> name) {
        List<T> result = new ArrayList<>(items);
        result.sort(by(name));
        return result;
    }

    /** 0 = normal name, 1 = "Other"/"Others", 2 = empty */
    private static int rank(String value) {
        String k = key(value);
        if (k.isEmpty()) {
            return 2;
        }
        return (k.equals("other") || k.equals("others")) ? 1 : 0;
    }

    private static String key(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}