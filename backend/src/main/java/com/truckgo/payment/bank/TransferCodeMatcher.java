package com.truckgo.payment.bank;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds an order code (TGyyMMdd-XXXXXX) in a transfer's content. Banks often drop spaces, dashes and accents or
 * append their own text, so the content is reduced to upper-case letters and digits first. The configured prefix
 * ("TRUCKGO TG…") is preferred; a bare code is accepted too because the code itself is specific enough.
 */
public final class TransferCodeMatcher {
    private static final Pattern CODE = Pattern.compile("TG(\\d{6})([A-Z0-9]{6})");

    private TransferCodeMatcher() { }

    public static Optional<String> find(String content, String prefix) {
        if (content == null) return Optional.empty();
        String text = squash(content);
        String p = squash(prefix == null ? "" : prefix);
        if (!p.isEmpty()) {
            int at = text.indexOf(p);
            while (at >= 0) {
                Matcher m = CODE.matcher(text).region(at + p.length(), text.length());
                if (m.lookingAt()) return Optional.of("TG" + m.group(1) + "-" + m.group(2));
                at = text.indexOf(p, at + 1);
            }
        }
        Matcher m = CODE.matcher(text);
        return m.find() ? Optional.of("TG" + m.group(1) + "-" + m.group(2)) : Optional.empty();
    }

    static String squash(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace('đ', 'd').replace('Đ', 'D')
                .toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }
}
