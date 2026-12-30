package com.lifeloop.ai;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Month;
import java.time.Year;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Focused, zero-dependency Tamil-script helper for:
 * - All 12 Tamil month names (ஜனவரி–டிசம்பர்).
 * - Tamil number words (ஒன்று–முப்பது + common combinations & rupee scales).
 * - Common Tamil relative date expressions (நாளைக்கு, நாளை மறுநாள், N நாட்கள் கழித்து, அடுத்த வாரம், அடுத்த மாதம் N).
 */
public final class TamilNlpUtils {

    private static final Map<String, Month> TAMIL_MONTHS = new LinkedHashMap<>();
    static {
        TAMIL_MONTHS.put("ஜனவரி", Month.JANUARY);
        TAMIL_MONTHS.put("பிப்ரவரி", Month.FEBRUARY);
        TAMIL_MONTHS.put("மார்ச்", Month.MARCH);
        TAMIL_MONTHS.put("ஏப்ரல்", Month.APRIL);
        TAMIL_MONTHS.put("மே", Month.MAY);
        TAMIL_MONTHS.put("ஜூன்", Month.JUNE);
        TAMIL_MONTHS.put("ஜூலை", Month.JULY);
        TAMIL_MONTHS.put("ஆகஸ்ட்", Month.AUGUST);
        TAMIL_MONTHS.put("செப்டம்பர்", Month.SEPTEMBER);
        TAMIL_MONTHS.put("அக்டோபர்", Month.OCTOBER);
        TAMIL_MONTHS.put("நவம்பர்", Month.NOVEMBER);
        TAMIL_MONTHS.put("டிசம்பர்", Month.DECEMBER);
    }

    // Ordered longer-first so compound words match before shorter roots
    private static final Map<String, Integer> TAMIL_NUMBERS = new LinkedHashMap<>();
    static {
        TAMIL_NUMBERS.put("பத்தாயிரம்", 10_000);
        TAMIL_NUMBERS.put("ஐயாயிரம்", 5_000);
        TAMIL_NUMBERS.put("நாலாயிரம்", 4_000);
        TAMIL_NUMBERS.put("மூவாயிரம்", 3_000);
        TAMIL_NUMBERS.put("இரண்டாயிரம்", 2_000);
        TAMIL_NUMBERS.put("ரெண்டாயிரம்", 2_000);
        TAMIL_NUMBERS.put("ஓராயிரம்", 1_000);
        TAMIL_NUMBERS.put("ஆயிரம்", 1_000);
        TAMIL_NUMBERS.put("ஐநூறு", 500);
        TAMIL_NUMBERS.put("முன்னூறு", 300);
        TAMIL_NUMBERS.put("இருநூறு", 200);
        TAMIL_NUMBERS.put("நூறு", 100);
        TAMIL_NUMBERS.put("இருபத்தொன்பது", 29);
        TAMIL_NUMBERS.put("இருபத்தெட்டு", 28);
        TAMIL_NUMBERS.put("இருபத்தேழு", 27);
        TAMIL_NUMBERS.put("இருபத்தாறு", 26);
        TAMIL_NUMBERS.put("இருபத்தைந்து", 25);
        TAMIL_NUMBERS.put("இருபத்துநான்கு", 24);
        TAMIL_NUMBERS.put("இருபத்துமூன்று", 23);
        TAMIL_NUMBERS.put("இருபத்திரண்டு", 22);
        TAMIL_NUMBERS.put("இருபத்தொன்று", 21);
        TAMIL_NUMBERS.put("முப்பத்தொன்று", 31);
        TAMIL_NUMBERS.put("பத்தொன்பது", 19);
        TAMIL_NUMBERS.put("பதினெட்டு", 18);
        TAMIL_NUMBERS.put("பதினேழு", 17);
        TAMIL_NUMBERS.put("பதினாறு", 16);
        TAMIL_NUMBERS.put("பதினைந்து", 15);
        TAMIL_NUMBERS.put("பதினான்கு", 14);
        TAMIL_NUMBERS.put("பதிமூன்று", 13);
        TAMIL_NUMBERS.put("பன்னிரண்டு", 12);
        TAMIL_NUMBERS.put("பதினொன்று", 11);
        TAMIL_NUMBERS.put("தொண்ணூறு", 90);
        TAMIL_NUMBERS.put("எண்பது", 80);
        TAMIL_NUMBERS.put("எழுபது", 70);
        TAMIL_NUMBERS.put("அறுபது", 60);
        TAMIL_NUMBERS.put("ஐம்பது", 50);
        TAMIL_NUMBERS.put("நாற்பது", 40);
        TAMIL_NUMBERS.put("முப்பது", 30);
        TAMIL_NUMBERS.put("இருபது", 20);
        TAMIL_NUMBERS.put("இருபத்து", 20);
        TAMIL_NUMBERS.put("முப்பத்து", 30);
        TAMIL_NUMBERS.put("பத்தாம்", 10);
        TAMIL_NUMBERS.put("பத்து", 10);
        TAMIL_NUMBERS.put("ஒன்பது", 9);
        TAMIL_NUMBERS.put("எட்டு", 8);
        TAMIL_NUMBERS.put("ஏழு", 7);
        TAMIL_NUMBERS.put("ஆறு", 6);
        TAMIL_NUMBERS.put("ஐந்தாம்", 5);
        TAMIL_NUMBERS.put("ஐந்து", 5);
        TAMIL_NUMBERS.put("அஞ்சு", 5);
        TAMIL_NUMBERS.put("நான்கு", 4);
        TAMIL_NUMBERS.put("நாலு", 4);
        TAMIL_NUMBERS.put("மூன்று", 3);
        TAMIL_NUMBERS.put("மூணு", 3);
        TAMIL_NUMBERS.put("இரண்டு", 2);
        TAMIL_NUMBERS.put("ரெண்டு", 2);
        TAMIL_NUMBERS.put("ஒன்று", 1);
        TAMIL_NUMBERS.put("ஒண்ணு", 1);
        TAMIL_NUMBERS.put("ஒரு", 1);
    }

    private static final String TAMIL_MONTH_REGEX = String.join("|", TAMIL_MONTHS.keySet());
    private static final String TAMIL_NUMBER_REGEX = String.join("|", TAMIL_NUMBERS.keySet());

    // e.g., "டிசம்பர் 25", "டிசம்பர் 25, 2027", "டிசம்பர் இருபத்தைந்து"
    private static final Pattern TAMIL_MONTH_DAY_PATTERN = Pattern.compile(
            "(" + TAMIL_MONTH_REGEX + ")\\s+(\\d{1,2}(?!\\d)|" + TAMIL_NUMBER_REGEX + ")(?:\\s*(?:ஆம்|ம்)?\\s*(?:தேதி)?)?(?:[,\\s]+(\\d{4}))?(?:\\s*அன்று)?"
    );

    // e.g., "25 டிசம்பர்", "10 ஜனவரி 2027", "பதினைந்து மார்ச்"
    private static final Pattern TAMIL_DAY_MONTH_PATTERN = Pattern.compile(
            "(\\d{1,2}(?!\\d)|" + TAMIL_NUMBER_REGEX + ")(?:\\s*(?:ஆம்|ம்)?\\s*(?:தேதி)?)?\\s+(" + TAMIL_MONTH_REGEX + ")(?:[,\\s]+(\\d{4}))?(?:\\s*அன்று)?"
    );

    // Tamil dative consonant stems that take euphonic "ு" (\u0BC1) before "க்கு" (e.g., ராகுல்+உக்கு = ராகுலுக்கு)
    private static final Pattern TAMIL_EUPHONIC_U_STEM = Pattern.compile("([னணரலளழஷஸம])\\u0BC1$");

    // Standalone Tamil relative date tokens safe to remove from event titles
    private static final Pattern TAMIL_RELATIVE_DATE_STRIP_PATTERN = Pattern.compile(
            "(?:நாளை\\s+மறுநாள்|அடுத்த\\s+வாரம்|நாளைக்கு|நாளை|இன்னைக்கு|இன்று|நேற்று|நேத்து)(?:\\s*அன்று)?"
    );

    // e.g., "மூன்று நாட்கள் கழித்து", "5 நாட்கள் கழித்து", "இரண்டு நாட்களுக்குப் பிறகு"
    private static final Pattern TAMIL_AFTER_DAYS_PATTERN = Pattern.compile(
            "(\\d{1,3}|" + TAMIL_NUMBER_REGEX + ")\\s+(?:நாட்கள்|நாள்|நாட்களுக்கு|நாட்களுக்குப்)\\s*(?:கழித்து|பிறகு|அப்புறம்)"
    );

    // e.g., "அடுத்த மாதம் 10", "அடுத்த மாதம் 10ஆம் தேதி", "அடுத்த மாதம் பத்தாம் தேதி"
    private static final Pattern TAMIL_NEXT_MONTH_DAY_PATTERN = Pattern.compile(
            "அடுத்த\\s+மாதம்\\s+(\\d{1,2}|" + TAMIL_NUMBER_REGEX + ")(?:ஆம்|ம்)?\\s*(?:தேதி)?"
    );

    // e.g., "மூன்று வாரம் கழித்து" / "2 வாரம் கழித்து"
    private static final Pattern TAMIL_AFTER_WEEKS_PATTERN = Pattern.compile(
            "(\\d{1,2}|" + TAMIL_NUMBER_REGEX + ")\\s+(?:வாரம்|வாரங்கள்)\\s*(?:கழித்து|பிறகு|அப்புறம்)"
    );

    // e.g., "ராகுலுக்கு இரண்டாயிரம் ரூபாய் கொடுத்தேன்" / "ராகுலுக்கு 2000 ரூபாய் கொடுத்தேன்"
    private static final Pattern TAMIL_NUMBER_RUPEE_PATTERN = Pattern.compile(
            "(" + TAMIL_NUMBER_REGEX + "(?:\\s+(?:" + TAMIL_NUMBER_REGEX + "))?)\\s*(?:ரூபாய்|ரூ)"
    );

    private TamilNlpUtils() {}

    public static Integer parseTamilNumberWord(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.trim();
        if (clean.matches("\\d+")) {
            try { return Integer.parseInt(clean); } catch (NumberFormatException ignored) { return null; }
        }
        Integer direct = TAMIL_NUMBERS.get(clean);
        if (direct != null) return direct;

        // Practical two-word combination: e.g., "இருபது ஐந்து" -> 25, "இரண்டு ஆயிரம்" -> 2000
        String[] parts = clean.split("\\s+");
        if (parts.length == 2) {
            Integer a = TAMIL_NUMBERS.get(parts[0]);
            Integer b = TAMIL_NUMBERS.get(parts[1]);
            if (a != null && b != null) {
                if (b == 100 || b == 1000) return a * b;
                if (a >= 20 && a % 10 == 0 && b < 10) return a + b;
                if (a >= 100 && b < a) return a + b;
            }
        }
        return null;
    }

    public static BigDecimal extractTamilRupeeAmount(String raw) {
        if (raw == null || raw.isBlank()) return null;
        Matcher m = TAMIL_NUMBER_RUPEE_PATTERN.matcher(raw);
        if (!m.find()) return null;
        Integer value = parseTamilNumberWord(m.group(1));
        if (value == null || value <= 0) return null;
        return BigDecimal.valueOf(value).setScale(2);
    }

    public static LocalDate extractTamilDate(String raw, LocalDate today, boolean yearlyRecurrence) {
        if (raw == null || raw.isBlank()) return null;

        // 1. Relative day expressions (check longer "நாளை மறுநாள்" BEFORE "நாளை")
        if (raw.contains("நாளை மறுநாள்")) return today.plusDays(2);
        Matcher afterDays = TAMIL_AFTER_DAYS_PATTERN.matcher(raw);
        if (afterDays.find()) {
            Integer n = parseTamilNumberWord(afterDays.group(1));
            if (n != null && n >= 1 && n <= 365) return today.plusDays(n);
        }
        Matcher afterWeeks = TAMIL_AFTER_WEEKS_PATTERN.matcher(raw);
        if (afterWeeks.find()) {
            Integer w = parseTamilNumberWord(afterWeeks.group(1));
            if (w != null && w >= 1 && w <= 52) return today.plusWeeks(w);
        }
        if (raw.contains("அடுத்த வாரம்")) return today.plusDays(7);
        Matcher nextMonthDay = TAMIL_NEXT_MONTH_DAY_PATTERN.matcher(raw);
        if (nextMonthDay.find()) {
            Integer day = parseTamilNumberWord(nextMonthDay.group(1));
            if (day != null && day >= 1 && day <= 31) {
                YearMonth ym = YearMonth.from(today).plusMonths(1);
                return ym.atDay(Math.min(day, ym.lengthOfMonth()));
            }
        }
        if (raw.contains("நாளைக்கு") || raw.contains("நாளை")) return today.plusDays(1);
        if (raw.contains("இன்னைக்கு") || raw.contains("இன்று")) return today;
        if (raw.contains("நேற்று") || raw.contains("நேத்து")) return today.minusDays(1);

        // 2. Tamil month + day ("டிசம்பர் 25", "டிசம்பர் இருபத்தைந்து")
        Matcher md = TAMIL_MONTH_DAY_PATTERN.matcher(raw);
        if (md.find()) {
            Month month = TAMIL_MONTHS.get(md.group(1));
            Integer day = parseTamilNumberWord(md.group(2));
            Integer year = md.group(3) != null ? Integer.parseInt(md.group(3)) : null;
            return buildSafeDate(month, day, year, today, yearlyRecurrence);
        }

        // 3. Day + Tamil month ("25 டிசம்பர்", "பதினைந்து மார்ச்")
        Matcher dm = TAMIL_DAY_MONTH_PATTERN.matcher(raw);
        if (dm.find()) {
            Integer day = parseTamilNumberWord(dm.group(1));
            Month month = TAMIL_MONTHS.get(dm.group(2));
            Integer year = dm.group(3) != null ? Integer.parseInt(dm.group(3)) : null;
            return buildSafeDate(month, day, year, today, yearlyRecurrence);
        }

        return null;
    }

    public static boolean hasTamilMonth(String raw) {
        if (raw == null || raw.isBlank()) return false;
        for (String month : TAMIL_MONTHS.keySet()) {
            if (raw.contains(month)) return true;
        }
        return false;
    }

    /**
     * Carefully normalizes Tamil dative suffixes on person names without corrupting bare names
     * or legitimate "-u" endings inflected with "-வுக்கு" (e.g., பாபுவுக்கு -> பாபு, பாலுவுக்கு -> பாலு).
     *
     * Examples:
     * - ராகுலுக்கு -> ராகுல்
     * - அருணுக்கு -> அருண்
     * - குமாருக்கு -> குமார்
     * - முருகனுக்கு -> முருகன்
     * - சுரேஷுக்கு -> சுரேஷ்
     * - பிரியாவுக்கு -> பிரியா
     * - பாபுவுக்கு -> பாபு
     * - மணிக்கு -> மணி
     * - விஜய்க்கு -> விஜய்
     * - பாபு (uninflected) -> பாபு
     */
    public static String normalizeDativeName(String rawName) {
        if (rawName == null || rawName.isBlank()) return "";
        String clean = rawName.trim();

        // 1. Vowel / "-u" ending stems take "-வுக்கு" or colloquial "-யுக்கு" (preserve trailing "ு"!)
        for (String suffix : new String[] { "வுக்கு", "யுக்கு" }) {
            if (clean.endsWith(suffix) && clean.length() > suffix.length() + 1) {
                return clean.substring(0, clean.length() - suffix.length());
            }
        }

        // 2. Consonant/front-vowel stems take "-க்கு"; restore pulli (\u0BCD) ONLY for euphonic "ு" (\u0BC1)
        if (clean.endsWith("க்கு") && clean.length() > "க்கு".length() + 1) {
            String stem = clean.substring(0, clean.length() - "க்கு".length());
            Matcher m = TAMIL_EUPHONIC_U_STEM.matcher(stem);
            if (m.find() && stem.length() > 2) {
                return stem.substring(0, stem.length() - 1) + "\u0BCD";
            }
            return stem;
        }

        // 3. No recognized dative suffix -> leave untouched so legitimate names are never corrupted
        return clean;
    }

    /**
     * Strips matched Tamil date expressions (month+day, day+month, relative dates) from an event title.
     * Leaves standalone month words without a day intact (e.g., "மே தின விழா", "டிசம்பர் கொண்டாட்டம்").
     * Also returns the original text untouched if stripping would leave an empty title.
     */
    public static String stripTamilDateExpression(String raw) {
        if (raw == null || raw.isBlank()) return raw;
        String cleaned = raw;
        cleaned = TAMIL_NEXT_MONTH_DAY_PATTERN.matcher(cleaned).replaceAll(" ");
        cleaned = TAMIL_AFTER_DAYS_PATTERN.matcher(cleaned).replaceAll(" ");
        cleaned = TAMIL_AFTER_WEEKS_PATTERN.matcher(cleaned).replaceAll(" ");
        cleaned = TAMIL_MONTH_DAY_PATTERN.matcher(cleaned).replaceAll(" ");
        cleaned = TAMIL_DAY_MONTH_PATTERN.matcher(cleaned).replaceAll(" ");
        cleaned = TAMIL_RELATIVE_DATE_STRIP_PATTERN.matcher(cleaned).replaceAll(" ");
        cleaned = cleaned
                .replaceAll("\\s+", " ")
                .replaceAll("^[\\s,.;:!\\-–—]+", "")
                .replaceAll("[\\s,.;:!\\-–—]+$", "")
                .trim();
        return cleaned.isEmpty() ? raw.trim() : cleaned;
    }

    public static String getTamilNumberRegex() {
        return TAMIL_NUMBER_REGEX;
    }

    private static LocalDate buildSafeDate(Month month, Integer day, Integer explicitYear, LocalDate today, boolean yearly) {
        if (month == null || day == null || day < 1 || day > 31) return null;
        int year = explicitYear != null ? explicitYear : today.getYear();
        try {
            int safeDay = (month == Month.FEBRUARY && day == 29 && !Year.isLeap(year))
                    ? 28 : Math.min(day, month.length(Year.isLeap(year)));
            LocalDate date = LocalDate.of(year, month, safeDay);
            if (explicitYear == null && date.isBefore(today)) {
                int nextYear = year + 1;
                int nextSafe = (month == Month.FEBRUARY && day == 29 && !Year.isLeap(nextYear))
                        ? 28 : Math.min(day, month.length(Year.isLeap(nextYear)));
                return LocalDate.of(nextYear, month, nextSafe);
            }
            return date;
        } catch (Exception e) {
            return null;
        }
    }
}
