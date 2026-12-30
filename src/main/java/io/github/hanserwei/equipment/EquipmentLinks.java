package io.github.hanserwei.equipment;

import java.net.URI;
import java.net.URISyntaxException;

/** Shared by write validation and presentation of untrusted, previously stored links. */
public final class EquipmentLinks {
    private EquipmentLinks() {}

    public static String safe(String value) {
        if (value == null || value.isBlank() || value.chars().anyMatch(Character::isISOControl)
            || value.indexOf('\\') >= 0) {
            return null;
        }
        var link = value.strip();
        try {
            var uri = new URI(link);
            if (link.startsWith("/") && !link.startsWith("//")
                && !uri.getPath().startsWith("//") && !uri.getPath().startsWith("/\\")) {
                return link;
            }
            if (("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                && uri.getHost() != null && uri.getPort() <= 65535) {
                return link;
            }
        } catch (URISyntaxException ignored) {
            // Invalid historical values must never become href or src attributes.
        }
        return null;
    }
}
