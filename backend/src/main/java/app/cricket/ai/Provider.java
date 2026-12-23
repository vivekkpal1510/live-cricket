package app.cricket.ai;

public interface Provider {
    enum Decision { ALLOW, BLOCK }
    class Unavailable extends RuntimeException {}
    final class QuotaExceeded extends Unavailable {
        public final long seconds;
        QuotaExceeded(long seconds) { this.seconds = seconds; }
    }

    default boolean savingQuota() { return false; }
    default long cooldownSeconds() { return 0; }

    boolean configured();
    com.fasterxml.jackson.databind.JsonNode ask(String question, java.util.Map<String,String> facts);
    java.util.List<String> commentaryBatch();
    String commentary(long seq, java.util.List<String> lines);
    java.util.List<String> summarize(java.util.List<java.util.List<String>> options);
    Decision moderate(String text);
}
