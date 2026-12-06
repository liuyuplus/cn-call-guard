package app.cncallguard;

final class UserRule {
    final String value;
    final String note;
    final boolean enabled;
    final long createdAtMillis;

    UserRule(String value, String note, boolean enabled, long createdAtMillis) {
        this.value = value == null ? "" : value;
        this.note = note == null ? "" : note.replace('\t', ' ').replace('\n', ' ').trim();
        this.enabled = enabled;
        this.createdAtMillis = createdAtMillis;
    }
}
