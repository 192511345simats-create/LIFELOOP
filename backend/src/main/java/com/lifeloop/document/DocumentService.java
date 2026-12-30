package com.lifeloop.document;

import com.lifeloop.document.DocumentDtos.*;
import com.lifeloop.enums.DocumentCategory;
import java.time.LocalDate;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;

public interface DocumentService {
    DocumentResponse uploadDocument(
            Long userId,
            MultipartFile file,
            String displayName,
            DocumentCategory category,
            LocalDate expiryDate,
            String description,
            String ipAddress
    );
    List<DocumentResponse> listDocuments(Long userId, String query, DocumentCategory category, Boolean archived, Boolean expiringSoon);
    DocumentResponse getDocument(Long userId, Long documentId, String ipAddress);
    DocumentResponse updateDocument(Long userId, Long documentId, DocumentUpdateRequest request, String ipAddress);
    DecryptedDocumentPayload loadDecryptedContent(Long userId, Long documentId, boolean downloadAudit, String ipAddress);
    DocumentOcrResponse getDecryptedOcrText(Long userId, Long documentId, String ipAddress);
    DocumentOcrResponse rerunOcr(Long userId, Long documentId, String ipAddress);
    DocumentAskResponse askDocumentWithAuthorization(Long userId, Long documentId, DocumentAskRequest request, String ipAddress);
    OcrStatusResponse getOcrStatus();
    void deleteDocument(Long userId, Long documentId, String ipAddress);
}
