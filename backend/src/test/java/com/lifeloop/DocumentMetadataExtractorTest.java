package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;

import com.lifeloop.document.DocumentMetadataExtractor;
import com.lifeloop.document.DocumentMetadataExtractor.ExtractedMetadata;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class DocumentMetadataExtractorTest {

    private final DocumentMetadataExtractor extractor = new DocumentMetadataExtractor();

    @Test
    void extractsInvoiceNumberDatesAmountsAndSuggestedExpiry() {
        String text = """
                LIFELOOP DEMO ELECTRICITY BOARD
                Invoice No: INV-2026-101
                Consumer Number: EB998877
                Bill Date: 20/12/2026
                Total Amount: Rs. 1,250.50
                Due Date: 2027-01-05
                """;

        ExtractedMetadata meta = extractor.extract(text);
        assertThat(meta.documentNumbers()).contains("INV-2026-101", "EB998877");
        assertThat(meta.dates()).contains("2026-12-20", "2027-01-05");
        assertThat(meta.amounts()).contains("₹1250.50");
        assertThat(meta.suggestedExpiryDate()).isEqualTo(LocalDate.of(2027, 1, 5));
    }

    @Test
    void extractsTextualMonthsAndRupeeSymbol() {
        String text = """
                Policy No: POL-774422
                Issued: December 15, 2026
                Premium Paid: ₹4500.00
                Valid Until: 15 Dec 2027
                """;

        ExtractedMetadata meta = extractor.extract(text);
        assertThat(meta.documentNumbers()).contains("POL-774422");
        assertThat(meta.dates()).contains("2026-12-15", "2027-12-15");
        assertThat(meta.amounts()).contains("₹4500.00");
        assertThat(meta.suggestedExpiryDate()).isEqualTo(LocalDate.of(2027, 12, 15));
    }

    @Test
    void handlesEmptyAndNoisyTextSafely() {
        assertThat(extractor.extract(null).documentNumbers()).isEmpty();
        assertThat(extractor.extract("   ").amounts()).isEmpty();
        assertThat(extractor.extract("no structured details here").suggestedExpiryDate()).isNull();
    }
}
