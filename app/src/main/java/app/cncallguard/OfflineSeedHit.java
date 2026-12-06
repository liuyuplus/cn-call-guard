package app.cncallguard;

final class OfflineSeedHit {
    final String label;
    final String detail;
    final String source;
    final int confidence;
    final boolean marked;

    private OfflineSeedHit(String label, String detail, String source, int confidence, boolean marked) {
        this.label = label == null ? "" : label;
        this.detail = detail == null ? "" : detail;
        this.source = source == null ? "" : source;
        this.confidence = confidence;
        this.marked = marked;
    }

    static OfflineSeedHit known(String label, String detail, String source) {
        return new OfflineSeedHit(label, detail, source, 30, false);
    }

    static OfflineSeedHit fromDatabase(
            String label,
            String detail,
            String source,
            int confidence,
            boolean marked
    ) {
        return new OfflineSeedHit(label, detail, source, confidence, marked);
    }
}
