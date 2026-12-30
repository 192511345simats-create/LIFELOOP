package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;

import com.lifeloop.ai.TamilNlpUtils;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class TamilNlpUtilsTest {

    @Test
    void recognizesAllTwelveTamilMonths() {
        LocalDate base = LocalDate.of(2026, 1, 1);
        assertThat(TamilNlpUtils.extractTamilDate("ஜனவரி 15", base, true)).isEqualTo(LocalDate.of(2026, 1, 15));
        assertThat(TamilNlpUtils.extractTamilDate("பிப்ரவரி 28", base, true)).isEqualTo(LocalDate.of(2026, 2, 28));
        assertThat(TamilNlpUtils.extractTamilDate("மார்ச் 10", base, true)).isEqualTo(LocalDate.of(2026, 3, 10));
        assertThat(TamilNlpUtils.extractTamilDate("ஏப்ரல் 14", base, true)).isEqualTo(LocalDate.of(2026, 4, 14));
        assertThat(TamilNlpUtils.extractTamilDate("மே 1", base, true)).isEqualTo(LocalDate.of(2026, 5, 1));
        assertThat(TamilNlpUtils.extractTamilDate("ஜூன் 20", base, true)).isEqualTo(LocalDate.of(2026, 6, 20));
        assertThat(TamilNlpUtils.extractTamilDate("ஜூலை 5", base, true)).isEqualTo(LocalDate.of(2026, 7, 5));
        assertThat(TamilNlpUtils.extractTamilDate("ஆகஸ்ட் 15", base, true)).isEqualTo(LocalDate.of(2026, 8, 15));
        assertThat(TamilNlpUtils.extractTamilDate("செப்டம்பர் 30", base, true)).isEqualTo(LocalDate.of(2026, 9, 30));
        assertThat(TamilNlpUtils.extractTamilDate("அக்டோபர் 2", base, true)).isEqualTo(LocalDate.of(2026, 10, 2));
        assertThat(TamilNlpUtils.extractTamilDate("நவம்பர் 12", base, true)).isEqualTo(LocalDate.of(2026, 11, 12));
        assertThat(TamilNlpUtils.extractTamilDate("டிசம்பர் 25", base, true)).isEqualTo(LocalDate.of(2026, 12, 25));

        // Day before month + Tamil number word day
        assertThat(TamilNlpUtils.extractTamilDate("டிசம்பர் இருபத்தைந்து", base, true)).isEqualTo(LocalDate.of(2026, 12, 25));
        assertThat(TamilNlpUtils.extractTamilDate("பதினைந்து மார்ச்", base, true)).isEqualTo(LocalDate.of(2026, 3, 15));
        // Rolls to next year when date has already passed
        assertThat(TamilNlpUtils.extractTamilDate("ஜனவரி 5", LocalDate.of(2026, 12, 28), true)).isEqualTo(LocalDate.of(2027, 1, 5));
        // Leap-year safety for Feb 29
        assertThat(TamilNlpUtils.extractTamilDate("பிப்ரவரி 29", LocalDate.of(2026, 1, 1), true)).isEqualTo(LocalDate.of(2026, 2, 28));
    }

    @Test
    void recognizesTamilNumberWordsAndCombinations() {
        assertThat(TamilNlpUtils.parseTamilNumberWord("ஒன்று")).isEqualTo(1);
        assertThat(TamilNlpUtils.parseTamilNumberWord("இரண்டு")).isEqualTo(2);
        assertThat(TamilNlpUtils.parseTamilNumberWord("மூன்று")).isEqualTo(3);
        assertThat(TamilNlpUtils.parseTamilNumberWord("நான்கு")).isEqualTo(4);
        assertThat(TamilNlpUtils.parseTamilNumberWord("ஐந்து")).isEqualTo(5);
        assertThat(TamilNlpUtils.parseTamilNumberWord("பத்து")).isEqualTo(10);
        assertThat(TamilNlpUtils.parseTamilNumberWord("பதினைந்து")).isEqualTo(15);
        assertThat(TamilNlpUtils.parseTamilNumberWord("இருபது")).isEqualTo(20);
        assertThat(TamilNlpUtils.parseTamilNumberWord("முப்பது")).isEqualTo(30);
        assertThat(TamilNlpUtils.parseTamilNumberWord("இருபது ஐந்து")).isEqualTo(25);
        assertThat(TamilNlpUtils.parseTamilNumberWord("இரண்டு ஆயிரம்")).isEqualTo(2000);
        assertThat(TamilNlpUtils.parseTamilNumberWord("இரண்டாயிரம்")).isEqualTo(2000);
        assertThat(TamilNlpUtils.extractTamilRupeeAmount("இரண்டாயிரம் ரூபாய்")).isEqualByComparingTo(new BigDecimal("2000.00"));
        assertThat(TamilNlpUtils.extractTamilRupeeAmount("ஐநூறு ரூ")).isEqualByComparingTo(new BigDecimal("500.00"));
        assertThat(TamilNlpUtils.parseTamilNumberWord("unknownword")).isNull();
    }

    @Test
    void recognizesRelativeTamilDatesAndLeavesBareNextMonthNull() {
        LocalDate base = LocalDate.of(2026, 12, 28);
        assertThat(TamilNlpUtils.extractTamilDate("நாளைக்கு meeting", base, false)).isEqualTo(LocalDate.of(2026, 12, 29));
        assertThat(TamilNlpUtils.extractTamilDate("நாளை மறுநாள்", base, false)).isEqualTo(LocalDate.of(2026, 12, 30));
        assertThat(TamilNlpUtils.extractTamilDate("மூன்று நாட்கள் கழித்து", base, false)).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(TamilNlpUtils.extractTamilDate("அடுத்த வாரம்", base, false)).isEqualTo(LocalDate.of(2027, 1, 4));
        assertThat(TamilNlpUtils.extractTamilDate("அடுத்த மாதம் 10ஆம் தேதி", base, false)).isEqualTo(LocalDate.of(2027, 1, 10));
        assertThat(TamilNlpUtils.extractTamilDate("அடுத்த மாதம் பத்தாம் தேதி", base, false)).isEqualTo(LocalDate.of(2027, 1, 10));
        // Bare "அடுத்த மாதம்" (no specific day) MUST return null so assistant never guesses!
        assertThat(TamilNlpUtils.extractTamilDate("அடுத்த மாதம் மின்சார கட்டணம்", base, false)).isNull();
    }

    @Test
    void normalizesTamilDativeNamesWithoutCorruptingLegitimateNames() {
        // Consonant stems with euphonic "ு" before "க்கு"
        assertThat(TamilNlpUtils.normalizeDativeName("ராகுலுக்கு")).isEqualTo("ராகுல்");
        assertThat(TamilNlpUtils.normalizeDativeName("அருணுக்கு")).isEqualTo("அருண்");
        assertThat(TamilNlpUtils.normalizeDativeName("குமாருக்கு")).isEqualTo("குமார்");
        assertThat(TamilNlpUtils.normalizeDativeName("முருகனுக்கு")).isEqualTo("முருகன்");
        assertThat(TamilNlpUtils.normalizeDativeName("சுரேஷுக்கு")).isEqualTo("சுரேஷ்");
        assertThat(TamilNlpUtils.normalizeDativeName("தமிழுக்கு")).isEqualTo("தமிழ்");
        assertThat(TamilNlpUtils.normalizeDativeName("ராமுக்கு")).isEqualTo("ராம்");

        // Vowel / "-u" ending stems inflected with "-வுக்கு" (must preserve trailing "ு"!)
        assertThat(TamilNlpUtils.normalizeDativeName("பிரியாவுக்கு")).isEqualTo("பிரியா");
        assertThat(TamilNlpUtils.normalizeDativeName("அம்மாவுக்கு")).isEqualTo("அம்மா");
        assertThat(TamilNlpUtils.normalizeDativeName("அப்பாவுக்கு")).isEqualTo("அப்பா");
        assertThat(TamilNlpUtils.normalizeDativeName("பாபுவுக்கு")).isEqualTo("பாபு");
        assertThat(TamilNlpUtils.normalizeDativeName("பாலுவுக்கு")).isEqualTo("பாலு");
        assertThat(TamilNlpUtils.normalizeDativeName("வேலுவுக்கு")).isEqualTo("வேலு");
        assertThat(TamilNlpUtils.normalizeDativeName("ரகுவுக்கு")).isEqualTo("ரகு");

        // "-i" / "-y" ending stems with "-க்கு"
        assertThat(TamilNlpUtils.normalizeDativeName("மணிக்கு")).isEqualTo("மணி");
        assertThat(TamilNlpUtils.normalizeDativeName("விஜய்க்கு")).isEqualTo("விஜய்");
        assertThat(TamilNlpUtils.normalizeDativeName("லட்சுமிக்கு")).isEqualTo("லட்சுமி");

        // Uninflected bare names & English names MUST stay completely untouched
        assertThat(TamilNlpUtils.normalizeDativeName("பாபு")).isEqualTo("பாபு");
        assertThat(TamilNlpUtils.normalizeDativeName("பாலு")).isEqualTo("பாலு");
        assertThat(TamilNlpUtils.normalizeDativeName("ராகுல்")).isEqualTo("ராகுல்");
        assertThat(TamilNlpUtils.normalizeDativeName("குமார்")).isEqualTo("குமார்");
        assertThat(TamilNlpUtils.normalizeDativeName("பிரியா")).isEqualTo("பிரியா");
        assertThat(TamilNlpUtils.normalizeDativeName("Rahul")).isEqualTo("Rahul");
    }

    @Test
    void stripsMatchedTamilDatesWithoutCorruptingLegitimateTitles() {
        assertThat(TamilNlpUtils.stripTamilDateExpression("என் நண்பன் பிறந்தநாள் டிசம்பர் 25"))
                .isEqualTo("என் நண்பன் பிறந்தநாள்");
        assertThat(TamilNlpUtils.stripTamilDateExpression("டிசம்பர் 25 அன்று என் நண்பன் பிறந்தநாள்"))
                .isEqualTo("என் நண்பன் பிறந்தநாள்");
        assertThat(TamilNlpUtils.stripTamilDateExpression("25 டிசம்பர் என் நண்பன் பிறந்தநாள்"))
                .isEqualTo("என் நண்பன் பிறந்தநாள்");
        assertThat(TamilNlpUtils.stripTamilDateExpression("என் அண்ணன் திருமண நாள் ஜனவரி 14"))
                .isEqualTo("என் அண்ணன் திருமண நாள்");
        assertThat(TamilNlpUtils.stripTamilDateExpression("நாளை மறுநாள் மருத்துவர் சந்திப்பு"))
                .isEqualTo("மருத்துவர் சந்திப்பு");

        // Safety: standalone month names or month + 4-digit year MUST NOT be stripped or misparsed
        assertThat(TamilNlpUtils.stripTamilDateExpression("மே தின விழா"))
                .isEqualTo("மே தின விழா");
        assertThat(TamilNlpUtils.stripTamilDateExpression("டிசம்பர் கொண்டாட்டம்"))
                .isEqualTo("டிசம்பர் கொண்டாட்டம்");
        assertThat(TamilNlpUtils.stripTamilDateExpression("ஜனவரி 2027 திட்டமிடல்"))
                .isEqualTo("ஜனவரி 2027 திட்டமிடல்");
        assertThat(TamilNlpUtils.extractTamilDate("ஜனவரி 2027 திட்டமிடல்", LocalDate.of(2026, 12, 28), false))
                .isNull();
    }
}
