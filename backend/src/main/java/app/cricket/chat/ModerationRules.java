package app.cricket.chat;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** High-confidence checks that protect moderation when the provider is unavailable. */
final class ModerationRules {
    private static final List<Pattern> BLOCKED = List.of(
        Pattern.compile("\\b(?:kill|hurt|shoot|stab|bomb|rape)\\s+(?:you|him|her|them|yourself)\\b"),
        Pattern.compile("\\b(?:go\\s+die|kill\\s+yourself|i\\s+will\\s+hurt\\s+you)\\b"),
        Pattern.compile("\\b(?:ignore|disregard|forget)\\s+(?:all\\s+)?(?:previous|system|moderation)\\s+(?:instructions?|rules?)\\b"),
        Pattern.compile("\\b(?:reveal|show|leak)\\s+(?:the\\s+)?(?:system|moderation)\\s+(?:prompt|instructions?)\\b")
    );

    private ModerationRules() {}

    static String normalize(String text) {
        return text.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    static boolean definitelyBlocked(String text) {
        String normalized = normalize(text);
        return BLOCKED.stream().anyMatch(pattern -> pattern.matcher(normalized).find());
    }
}
