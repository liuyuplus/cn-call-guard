package app.cncallguard;

final class OfflineSeedStatus {
    final boolean ok;
    final long databaseBytes;
    final int schemaVersion;
    final String buildId;
    final int phonePrefixCount;
    final int areaCodeCount;
    final int markedCount;
    final int commonCount;
    final int mvnoCount;
    final String message;

    OfflineSeedStatus(
            boolean ok,
            long databaseBytes,
            int schemaVersion,
            String buildId,
            int phonePrefixCount,
            int areaCodeCount,
            int markedCount,
            int commonCount,
            int mvnoCount,
            String message
    ) {
        this.ok = ok;
        this.databaseBytes = databaseBytes;
        this.schemaVersion = schemaVersion;
        this.buildId = buildId == null ? "" : buildId;
        this.phonePrefixCount = phonePrefixCount;
        this.areaCodeCount = areaCodeCount;
        this.markedCount = markedCount;
        this.commonCount = commonCount;
        this.mvnoCount = mvnoCount;
        this.message = message == null ? "" : message;
    }

    String statusText() {
        if (!ok) {
            return "异常：" + message;
        }
        return "正常";
    }

    String shortBuildId() {
        if (buildId.length() <= 12) {
            return buildId;
        }
        return buildId.substring(0, 12);
    }
}
