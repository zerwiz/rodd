package org.zerwiz.rodd;

import java.net.URI;
import java.util.Locale;

/** Which page may use the microphone: Rödd's own, and no other. No Android. */
final class Origins {

    private Origins() {}

    /** True when {@code requesting} (a page origin or URL) has the same scheme, host and port as {@code own}. */
    static boolean same(String requesting, String own) {
        try {
            URI a = URI.create(requesting == null ? "" : requesting.trim());
            URI b = URI.create(own == null ? "" : own.trim());
            if (a.getScheme() == null || a.getHost() == null || b.getScheme() == null || b.getHost() == null) return false;
            String sa = a.getScheme().toLowerCase(Locale.ROOT);
            return sa.equals(b.getScheme().toLowerCase(Locale.ROOT))
                && a.getHost().equalsIgnoreCase(b.getHost())
                && port(a, sa) == port(b, sa);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static int port(URI u, String scheme) {
        if (u.getPort() != -1) return u.getPort();
        return "https".equals(scheme) ? 443 : "http".equals(scheme) ? 80 : -1;
    }
}
