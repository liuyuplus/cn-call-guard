package app.cncallguard;

final class DecisionResult {
    static final String ACTION_ALLOW = "allow";
    static final String ACTION_NOTIFY = "notify";

    final String rawNumber;
    final String normalizedNumber;
    final String action;
    final String label;
    final String reason;
    final int confidence;
    final String source;

    private DecisionResult(
            String rawNumber,
            String normalizedNumber,
            String action,
            String label,
            String reason,
            int confidence,
            String source
    ) {
        this.rawNumber = rawNumber == null ? "" : rawNumber;
        this.normalizedNumber = normalizedNumber == null ? "" : normalizedNumber;
        this.action = action;
        this.label = label;
        this.reason = reason;
        this.confidence = confidence;
        this.source = source;
    }

    static DecisionResult allow(String rawNumber, String normalizedNumber, String label, String reason, String source) {
        return new DecisionResult(rawNumber, normalizedNumber, ACTION_ALLOW, label, reason, 0, source);
    }

    static DecisionResult notify(String rawNumber, String normalizedNumber, String label, String reason, int confidence, String source) {
        return new DecisionResult(rawNumber, normalizedNumber, ACTION_NOTIFY, label, reason, confidence, source);
    }

    static DecisionResult fromOverlayExtras(
            String rawNumber,
            String normalizedNumber,
            String action,
            String label,
            String reason,
            int confidence,
            String source
    ) {
        String safeAction = ACTION_NOTIFY.equals(action) ? ACTION_NOTIFY : ACTION_ALLOW;
        return new DecisionResult(
                rawNumber,
                normalizedNumber,
                safeAction,
                label == null ? "" : label,
                reason == null ? "" : reason,
                confidence,
                source == null ? "" : source
        );
    }

    boolean shouldNotify() {
        return ACTION_NOTIFY.equals(action);
    }

    String actionText() {
        if (ACTION_NOTIFY.equals(action)) {
            return "仅提示";
        }
        return "放行";
    }

    String displayNumber() {
        String value = normalizedNumber.isEmpty() ? rawNumber : normalizedNumber;
        if (value == null || value.isEmpty()) {
            return "未知号码";
        }
        return value;
    }

    String maskedNumber() {
        String value = displayNumber();
        if (value.length() == 11 && value.chars().allMatch(Character::isDigit)) {
            return value.substring(0, 3) + "****" + value.substring(7);
        }
        if (value.length() > 7) {
            return value.substring(0, 3) + "****" + value.substring(value.length() - 3);
        }
        return value;
    }

    String summary() {
        return actionText() + " | " + label + " | " + reason;
    }
}
