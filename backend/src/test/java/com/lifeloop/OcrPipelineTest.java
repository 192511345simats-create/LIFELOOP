package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;

import com.lifeloop.config.DocumentProperties;
import com.lifeloop.document.OcrService.OcrDependencyStatus;
import com.lifeloop.document.OcrService.OcrResult;
import com.lifeloop.document.TesseractOcrService;
import com.lifeloop.enums.OcrStatus;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class OcrPipelineTest {

    private static final String EXPLICIT_TESS_PATH = "C:/Program Files/Tesseract-OCR/tesseract.exe";

    private BufferedImage renderDummyInvoiceImage() {
        BufferedImage img = new BufferedImage(1000, 420, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.setColor(Color.BLACK);
        g.setFont(new Font("SansSerif", Font.BOLD, 36));
        g.drawString("DEMO ELECTRICITY BILL", 40, 70);
        g.setFont(new Font("SansSerif", Font.PLAIN, 30));
        g.drawString("Invoice No: INV-2026-101", 40, 140);
        g.drawString("Date: 2026-12-20", 40, 205);
        g.drawString("Total Amount: Rs. 1250.00", 40, 270);
        g.drawString("Due Date: 2027-01-05", 40, 335);
        g.dispose();
        return img;
    }

    private byte[] generateDummyInvoicePng() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(renderDummyInvoiceImage(), "png", baos);
        return baos.toByteArray();
    }

    /**
     * Wraps a JPEG image inside a valid single-page PDF with NO text operators (simulates a scanned PDF).
     * pdftotext returns empty text, forcing pdftoppm rasterization + Tesseract OCR.
     */
    private byte[] generateScannedImageOnlyPdf() throws Exception {
        BufferedImage img = renderDummyInvoiceImage();
        ByteArrayOutputStream jpgOut = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", jpgOut);
        byte[] jpg = jpgOut.toByteArray();

        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        StringBuilder xref = new StringBuilder();
        int[] offsets = new int[7];

        pdf.write("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII));
        offsets[1] = pdf.size();
        pdf.write("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n".getBytes(StandardCharsets.US_ASCII));
        offsets[2] = pdf.size();
        pdf.write("2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n".getBytes(StandardCharsets.US_ASCII));
        offsets[3] = pdf.size();
        pdf.write("3 0 obj << /Type /Page /Parent 2 0 R /Resources << /XObject << /Im0 4 0 R >> >> /MediaBox [0 0 600 252] /Contents 5 0 R >> endobj\n".getBytes(StandardCharsets.US_ASCII));
        offsets[4] = pdf.size();
        String imgHeader = "4 0 obj << /Type /XObject /Subtype /Image /Width " + img.getWidth()
                + " /Height " + img.getHeight() + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length "
                + jpg.length + " >> stream\n";
        pdf.write(imgHeader.getBytes(StandardCharsets.US_ASCII));
        pdf.write(jpg);
        pdf.write("\nendstream endobj\n".getBytes(StandardCharsets.US_ASCII));
        offsets[5] = pdf.size();
        String contentStream = "q 600 0 0 252 0 0 cm /Im0 Do Q\n";
        String obj5 = "5 0 obj << /Length " + contentStream.length() + " >> stream\n" + contentStream + "endstream endobj\n";
        pdf.write(obj5.getBytes(StandardCharsets.US_ASCII));

        int xrefPos = pdf.size();
        xref.append("xref\n0 6\n");
        xref.append("0000000000 65535 f \n");
        for (int i = 1; i <= 5; i++) {
            xref.append(String.format("%010d 00000 n \n", offsets[i]));
        }
        xref.append("trailer << /Size 6 /Root 1 0 R >>\nstartxref\n").append(xrefPos).append("\n%%EOF\n");
        pdf.write(xref.toString().getBytes(StandardCharsets.US_ASCII));
        return pdf.toByteArray();
    }

    @Test
    void reportsDisabledAndUnavailableDependenciesGracefully() {
        DocumentProperties disabledProps = new DocumentProperties();
        disabledProps.setOcrEnabled(false);
        TesseractOcrService disabledSvc = new TesseractOcrService(disabledProps);
        assertThat(disabledSvc.extractText(new byte[] {1, 2, 3}, "png", "image/png").status())
                .isEqualTo(OcrStatus.DISABLED);
        assertThat(disabledSvc.getDependencyStatus().ocrEnabled()).isFalse();

        DocumentProperties missingProps = new DocumentProperties();
        missingProps.setOcrEnabled(true);
        missingProps.setTesseractPath("nonexistent-tesseract-xyz");
        missingProps.setPdftotextPath("nonexistent-pdftotext-xyz");
        missingProps.setPdftoppmPath("nonexistent-pdftoppm-xyz");
        TesseractOcrService missingSvc = new TesseractOcrService(missingProps);

        OcrDependencyStatus status = missingSvc.getDependencyStatus();
        assertThat(status.tesseractAvailable()).isFalse();
        assertThat(status.pdftotextAvailable()).isFalse();
        assertThat(status.pdftoppmAvailable()).isFalse();
        assertThat(status.installInstructions()).contains("Tesseract OCR").contains("Poppler");

        assertThat(missingSvc.extractText(new byte[] {1, 2, 3}, "png", "image/png").status())
                .isEqualTo(OcrStatus.UNAVAILABLE);
        assertThat(missingSvc.extractText("%PDF-1.4\n%%EOF".getBytes(StandardCharsets.UTF_8), "pdf", "application/pdf").status())
                .isEqualTo(OcrStatus.UNAVAILABLE);
    }

    @Test
    void runsRealTesseractOcrWithExplicitPathWhenInstalledOnHost() throws Exception {
        DocumentProperties props = new DocumentProperties();
        props.setOcrEnabled(true);
        props.setTesseractPath(EXPLICIT_TESS_PATH);
        TesseractOcrService svc = new TesseractOcrService(props);
        OcrDependencyStatus status = svc.getDependencyStatus();
        Assumptions.assumeTrue(status.tesseractAvailable(), "Tesseract not installed at explicit path — skipping live OCR test");

        assertThat(status.tesseractPath()).isEqualTo("C:\\Program Files\\Tesseract-OCR\\tesseract.exe");
        byte[] invoicePng = generateDummyInvoicePng();
        OcrResult result = svc.extractText(invoicePng, "png", "image/png");
        assertThat(result.status()).isEqualTo(OcrStatus.COMPLETED);
        assertThat(result.extractedText()).contains("INV-2026-101").contains("1250");
    }

    @Test
    void extractsTextFromDigitalPdfWhenPopplerInstalledOnHost() {
        DocumentProperties props = new DocumentProperties();
        props.setOcrEnabled(true);
        props.setTesseractPath(EXPLICIT_TESS_PATH);
        TesseractOcrService svc = new TesseractOcrService(props);
        OcrDependencyStatus status = svc.getDependencyStatus();
        Assumptions.assumeTrue(status.pdftotextAvailable(), "Poppler pdftotext not installed on host — skipping live PDF test");

        String pdf = "%PDF-1.4\n"
                + "1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n"
                + "2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n"
                + "3 0 obj << /Type /Page /Parent 2 0 R /Resources << /Font << /F1 4 0 R >> >> /MediaBox [0 0 612 792] /Contents 5 0 R >> endobj\n"
                + "4 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n"
                + "5 0 obj << /Length 74 >> stream\n"
                + "BT /F1 18 Tf 72 700 Td (Invoice No INV-2026-777 Amount Rs 950.00) Tj ET\n"
                + "endstream endobj\n"
                + "xref\n0 6\n0000000000 65535 f \n0000000009 00000 n \n0000000058 00000 n \n0000000115 00000 n \n0000000241 00000 n \n0000000311 00000 n \n"
                + "trailer << /Size 6 /Root 1 0 R >>\nstartxref\n436\n%%EOF\n";

        OcrResult result = svc.extractText(pdf.getBytes(StandardCharsets.US_ASCII), "pdf", "application/pdf");
        assertThat(result.status()).isEqualTo(OcrStatus.COMPLETED);
        assertThat(result.extractedText()).contains("INV-2026-777").contains("950.00");
    }

    @Test
    void runsRealScannedPdfOcrViaPdftoppmAndTesseractWhenInstalled() throws Exception {
        DocumentProperties props = new DocumentProperties();
        props.setOcrEnabled(true);
        props.setTesseractPath(EXPLICIT_TESS_PATH);
        TesseractOcrService svc = new TesseractOcrService(props);
        OcrDependencyStatus status = svc.getDependencyStatus();
        Assumptions.assumeTrue(
                status.tesseractAvailable() && status.pdftoppmAvailable(),
                "Tesseract or Poppler pdftoppm not installed — skipping scanned PDF OCR test"
        );

        byte[] scannedPdf = generateScannedImageOnlyPdf();
        OcrResult result = svc.extractText(scannedPdf, "pdf", "application/pdf");
        assertThat(result.status()).isEqualTo(OcrStatus.COMPLETED);
        assertThat(result.extractedText()).contains("INV-2026-101").contains("1250");
    }
}
