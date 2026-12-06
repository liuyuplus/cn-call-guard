package app.cncallguard;

final class NumberNormalizer {
    private NumberNormalizer() {
    }

    static NormalizedNumber normalize(String rawNumber) {
        String raw = rawNumber == null ? "" : rawNumber.trim();
        if (raw.isEmpty()) {
            return new NormalizedNumber(raw, "", true, false, false, false, false);
        }

        String compact = raw
                .replace(" ", "")
                .replace("-", "")
                .replace("(", "")
                .replace(")", "");

        if (compact.startsWith("+86")) {
            compact = compact.substring(3);
        } else if (compact.startsWith("0086")) {
            compact = compact.substring(4);
        } else if (compact.startsWith("86") && compact.length() == 13) {
            compact = compact.substring(2);
        } else if (compact.startsWith("+400") || compact.startsWith("+800")) {
            compact = compact.substring(1);
        }

        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < compact.length(); i++) {
            char c = compact.charAt(i);
            if (c >= '0' && c <= '9') {
                digits.append(c);
            }
        }

        String normalized = digits.toString();
        if (normalized.length() == 13 && normalized.startsWith("861")) {
            normalized = normalized.substring(2);
        }
        normalized = stripDomesticAccessPrefix(normalized);

        boolean international = (compact.startsWith("+") && !compact.startsWith("+86"))
                || (compact.startsWith("00") && !compact.startsWith("0086"));
        boolean hidden = normalized.isEmpty();
        boolean mobile = normalized.length() == 11 && normalized.startsWith("1");
        boolean service400 = normalized.startsWith("400") || normalized.startsWith("800");
        boolean service95 = normalized.startsWith("95");

        return new NormalizedNumber(
                raw,
                normalized,
                hidden,
                international,
                mobile,
                service400,
                service95
        );
    }

    private static String stripDomesticAccessPrefix(String value) {
        if (value.startsWith("12583") && value.length() > 11) {
            return value.substring(Math.min(6, value.length()));
        }
        if (value.startsWith("1259023") && value.length() > 11) {
            return value.substring(7);
        }
        if (value.startsWith("1183348") && value.length() > 11) {
            return value.substring(7);
        }
        if (value.length() >= 15
                && (value.startsWith("17951")
                || value.startsWith("17911")
                || value.startsWith("17909")
                || value.startsWith("12593"))) {
            String stripped = value.substring(5);
            if (stripped.startsWith("0") || stripped.startsWith("1")) {
                return stripped;
            }
        }
        return value;
    }
}
