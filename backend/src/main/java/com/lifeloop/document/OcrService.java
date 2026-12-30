package com.lifeloop.document;

import com.lifeloop.enums.OcrStatus;

/**
 * Adapter interface for extracting searchable text from uploaded documents.
 * Implementations must never throw unhandled exceptions that lose uploaded files.
 */
public interface OcrService {
    record OcrResult(OcrStatus status, String extractedText) {}

    record OcrDependencyStatus(
            boolean ocrEnabled,
            boolean tesseractAvailable,
            String tesseractPath,
            boolean pdftotextAvailable,
            String pdftotextPath,
            boolean pdftoppmAvailable,
            String pdftoppmPath,
            String ocrLanguages,
            String installInstructions
    ) {}

    OcrResult extractText(byte[] content, String fileExtension, String mimeType);

    default OcrDependencyStatus getDependencyStatus() {
        return new OcrDependencyStatus(false, false, "", false, "", false, "", "eng",
                "OCR dependency status is unavailable for this adapter.");
    }
}
