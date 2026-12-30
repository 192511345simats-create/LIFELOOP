package com.lifeloop.document;

import java.time.LocalDate;
import java.time.Month;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Pure deterministic metadata extractor for OCR-extracted document text.
 * Runs locally without sending sensitive document contents to any external LLM.
 */
@Component
public class DocumentMetadataExtractor {

    public record ExtractedMetadata(
            List<String> documentNumbers,
            List<String> dates,
            List<String> amounts,
            LocalDate suggestedExpiryDate
    ) {
        public static ExtractedMetadata empty() {
            return new ExtractedMetadata(List.of(), List.of(), List.of(), null);
        }
    }

    private static final Pattern DOC_NUMBER_PATTERN = Pattern.compile(
            "(?i)\\b(?:invoice|bill|receipt|policy|consumer|account|acct|certificate|reference|ref|order|service)\\s*(?:no\\.?|number|num|id|#)\\s*[:#-]?\\s*([A-Z0-9][A-Z0-9/_-]{2,28})\\b"
    );

    private static final Pattern AMOUNT_LABELED_PATTERN = Pattern.compile(
            "(?i)\\b(?:total\\s+amount|grand\\s+total|net\\s+payable|amount\\s+due|amount\\s+payable|total\\s+due|total|amount|payable|paid)\\s*[:=-]?\\s*(?:₹|rs\\.?|inr)?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)"
    );

    private static final Pattern CURRENCY_AMOUNT_PATTERN = Pattern.compile(
            "(?i)(?:₹|rs\\.?|inr)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)"
    );

    private static final Pattern ISO_DATE_PATTERN = Pattern.compile("\\b(20\\d{2}-(?:0[1-9]|1[0-2])-(?:0[1-9]|[12]\\d|3[01]))\\b");
    private static final Pattern DMY_DATE_PATTERN = Pattern.compile("\\b(0?[1-9]|[12]\\d|3[01])[/\\-.](0?[1-9]|1[0-2])[/\\-.](20\\d{2})\\b");
    private static final Pattern TEXT_DATE_MDY = Pattern.compile(
            "(?i)\\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\s+(0?[1-9]|[12]\\d|3[01])(?:st|nd|rd|th)?[,\\s]+(20\\d{2})\\b"
    );
    private static final Pattern TEXT_DATE_DMY = Pattern.compile(
            "(?i)\\b(0?[1-9]|[12]\\d|3[01])(?:st|nd|rd|th)?\\s+(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)[,\\s]+(20\\d{2})\\b"
    );

    private static final Pattern EXPIRY_LINE_KEYWORDS = Pattern.compile(
            "(?i)\\b(?:expir(?:y|es|ation)|valid\\s+(?:until|thru|through|upto|up\\s+to)|due\\s+date|payment\\s+due|renewal\\s+date|renew\\s+by|maturity\\s+date)\\b"
    );

    private static final Map<String, Month> MONTHS = Map.ofEntries(
            Map.entry("jan", Month.JANUARY), Map.entry("january", Month.JANUARY),
            Map.entry("feb", Month.FEBRUARY), Map.entry("february", Month.FEBRUARY),
            Map.entry("mar", Month.MARCH), Map.entry("march", Month.MARCH),
            Map.entry("apr", Month.APRIL), Map.entry("april", Month.APRIL),
            Map.entry("may", Month.MAY),
            Map.entry("jun", Month.JUNE), Map.entry("june", Month.JUNE),
            Map.entry("jul", Month.JULY), Map.entry("july", Month.JULY),
            Map.entry("aug", Month.AUGUST), Map.entry("august", Month.AUGUST),
            Map.entry("sep", Month.SEPTEMBER), Map.entry("sept", Month.SEPTEMBER), Map.entry("september", Month.SEPTEMBER),
            Map.entry("oct", Month.OCTOBER), Map.entry("october", Month.OCTOBER),
            Map.entry("nov", Month.NOVEMBER), Map.entry("november", Month.NOVEMBER),
            Map.entry("dec", Month.DECEMBER), Map.entry("december", Month.DECEMBER)
    );

    public ExtractedMetadata extract(String ocrText) {
        if (ocrText == null || ocrText.isBlank()) {
            return ExtractedMetadata.empty();
        }

        Set<String> docNumbers = new LinkedHashSet<>();
        Matcher docM = DOC_NUMBER_PATTERN.matcher(ocrText);
        while (docM.find() && docNumbers.size() < 6) {
            String candidate = docM.group(1).trim();
            if (candidate.length() >= 3 && candidate.matches(".*\\d.*")) {
                docNumbers.add(candidate);
            }
        }

        Set<String> amounts = new LinkedHashSet<>();
        Matcher labeledAmt = AMOUNT_LABELED_PATTERN.matcher(ocrText);
        while (labeledAmt.find() && amounts.size() < 8) {
            String formatted = normalizeAmount(labeledAmt.group(1));
            if (formatted != null) amounts.add(formatted);
        }
        Matcher currAmt = CURRENCY_AMOUNT_PATTERN.matcher(ocrText);
        while (currAmt.find() && amounts.size() < 8) {
            String formatted = normalizeAmount(currAmt.group(1));
            if (formatted != null) amounts.add(formatted);
        }

        Set<LocalDate> allDates = new LinkedHashSet<>();
        LocalDate suggestedExpiry = null;

        String[] lines = ocrText.split("\\R");
        for (String line : lines) {
            List<LocalDate> lineDates = extractDatesFromLine(line);
            for (LocalDate d : lineDates) {
                if (allDates.size() < 10) {
                    allDates.add(d);
                }
            }
            if (suggestedExpiry == null && !lineDates.isEmpty() && EXPIRY_LINE_KEYWORDS.matcher(line).find()) {
                suggestedExpiry = lineDates.get(0);
            }
        }

        List<String> isoDates = new ArrayList<>();
        for (LocalDate d : allDates) {
            isoDates.add(d.toString());
        }

        return new ExtractedMetadata(
                List.copyOf(docNumbers),
                List.copyOf(isoDates),
                List.copyOf(amounts),
                suggestedExpiry
        );
    }

    private List<LocalDate> extractDatesFromLine(String line) {
        List<LocalDate> found = new ArrayList<>();

        Matcher isoM = ISO_DATE_PATTERN.matcher(line);
        while (isoM.find()) {
            try {
                found.add(LocalDate.parse(isoM.group(1), DateTimeFormatter.ISO_LOCAL_DATE));
            } catch (DateTimeParseException ignored) {}
        }

        Matcher dmyM = DMY_DATE_PATTERN.matcher(line);
        while (dmyM.find()) {
            try {
                int day = Integer.parseInt(dmyM.group(1));
                int month = Integer.parseInt(dmyM.group(2));
                int year = Integer.parseInt(dmyM.group(3));
                found.add(LocalDate.of(year, month, day));
            } catch (Exception ignored) {}
        }

        Matcher tmdy = TEXT_DATE_MDY.matcher(line);
        while (tmdy.find()) {
            try {
                Month m = MONTHS.get(tmdy.group(1).toLowerCase(Locale.ROOT));
                int day = Integer.parseInt(tmdy.group(2));
                int year = Integer.parseInt(tmdy.group(3));
                if (m != null) found.add(LocalDate.of(year, m, day));
            } catch (Exception ignored) {}
        }

        Matcher tdmy = TEXT_DATE_DMY.matcher(line);
        while (tdmy.find()) {
            try {
                int day = Integer.parseInt(tdmy.group(1));
                Month m = MONTHS.get(tdmy.group(2).toLowerCase(Locale.ROOT));
                int year = Integer.parseInt(tdmy.group(3));
                if (m != null) found.add(LocalDate.of(year, m, day));
            } catch (Exception ignored) {}
        }

        return found;
    }

    private String normalizeAmount(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.replace(",", "").trim();
        if (!clean.matches("\\d+(?:\\.\\d{1,2})?")) return null;
        try {
            double val = Double.parseDouble(clean);
            if (val <= 0 || val > 1_000_000_000) return null;
            return "₹" + clean;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
