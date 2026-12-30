package com.lifeloop.document;

import com.lifeloop.document.DocumentMetadataExtractor.ExtractedMetadata;
import com.lifeloop.entity.Document;
import com.lifeloop.enums.DocumentCategory;
import com.lifeloop.enums.OcrStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;

/**
 * DTOs for Secure Documents. Ordinary list/detail APIs never expose encrypted file bytes or OCR text.
 */
public class DocumentDtos {

    public record DocumentResponse(
            Long id,
            String displayName,
            String originalFilename,
            DocumentCategory category,
            String categoryLabel,
            String mimeType,
            String fileExtension,
            long fileSizeBytes,
            LocalDate expiryDate,
            String description,
            OcrStatus ocrStatus,
            boolean hasOcrText,
            boolean archived,
            boolean expired,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static DocumentResponse from(Document d) {
            boolean isExpired = d.getExpiryDate() != null && d.getExpiryDate().isBefore(LocalDate.now());
            return new DocumentResponse(
                    d.getId(),
                    d.getDisplayName(),
                    d.getOriginalFilename(),
                    d.getCategory(),
                    d.getCategory().getLabel(),
                    d.getMimeType(),
                    d.getFileExtension(),
                    d.getFileSizeBytes(),
                    d.getExpiryDate(),
                    d.getDescription(),
                    d.getOcrStatus(),
                    d.getOcrTextCiphertext() != null,
                    d.isArchived(),
                    isExpired,
                    d.getCreatedAt(),
                    d.getUpdatedAt()
            );
        }
    }

    public record DocumentUpdateRequest(
            @NotBlank(message = "Document name is required.")
            @Size(max = 200, message = "Document name must be at most 200 characters.")
            String displayName,

            @NotNull(message = "Category is required.")
            DocumentCategory category,

            LocalDate expiryDate,

            @Size(max = 500, message = "Description must be at most 500 characters.")
            String description,

            Boolean archived
    ) {}

    public record DocumentOcrResponse(
            Long documentId,
            OcrStatus ocrStatus,
            String extractedText,
            ExtractedMetadata metadata
    ) {
        public DocumentOcrResponse(Long documentId, OcrStatus ocrStatus, String extractedText) {
            this(documentId, ocrStatus, extractedText, ExtractedMetadata.empty());
        }

        @Override
        public String toString() {
            return "DocumentOcrResponse[documentId=" + documentId + ", ocrStatus=" + ocrStatus + ", text=REDACTED]";
        }
    }

    public record OcrStatusResponse(
            boolean ocrEnabled,
            boolean tesseractAvailable,
            String tesseractPath,
            boolean pdftotextAvailable,
            String pdftotextPath,
            boolean pdftoppmAvailable,
            String pdftoppmPath,
            String ocrLanguages,
            String installInstructions
    ) {
        public static OcrStatusResponse from(OcrService.OcrDependencyStatus s) {
            return new OcrStatusResponse(
                    s.ocrEnabled(),
                    s.tesseractAvailable(),
                    s.tesseractPath(),
                    s.pdftotextAvailable(),
                    s.pdftotextPath(),
                    s.pdftoppmAvailable(),
                    s.pdftoppmPath(),
                    s.ocrLanguages(),
                    s.installInstructions()
            );
        }
    }

    public record DocumentAskRequest(
            @NotBlank(message = "Question is required.")
            @Size(max = 500, message = "Question must be at most 500 characters.")
            String question,

            @NotNull(message = "Explicit authorization flag is required.")
            Boolean authorizedToShareOcr
    ) {}

    public record DocumentAskResponse(
            Long documentId,
            String answer,
            String providerUsed,
            boolean usedOcrText,
            ExtractedMetadata metadata
    ) {
        @Override
        public String toString() {
            return "DocumentAskResponse[documentId=" + documentId + ", providerUsed=" + providerUsed
                    + ", usedOcrText=" + usedOcrText + ", answer=REDACTED]";
        }
    }

    public record DecryptedDocumentPayload(
            String filename,
            String mimeType,
            byte[] content
    ) {}
}
