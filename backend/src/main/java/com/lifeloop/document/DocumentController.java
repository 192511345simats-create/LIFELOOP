package com.lifeloop.document;

import com.lifeloop.document.DocumentDtos.*;
import com.lifeloop.enums.DocumentCategory;
import com.lifeloop.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    private final DocumentService documentService;

    public DocumentController(DocumentService documentService) {
        this.documentService = documentService;
    }

    @GetMapping("/ocr/status")
    public ResponseEntity<OcrStatusResponse> ocrStatus() {
        SecurityUtils.requireCurrentUserId();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(documentService.getOcrStatus());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentResponse> upload(
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String displayName,
            @RequestParam DocumentCategory category,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate expiryDate,
            @RequestParam(required = false) String description,
            HttpServletRequest request
    ) {
        DocumentResponse created = documentService.uploadDocument(
                SecurityUtils.requireCurrentUserId(),
                file,
                displayName,
                category,
                expiryDate,
                description,
                request.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(created);
    }

    @GetMapping
    public ResponseEntity<List<DocumentResponse>> list(
            @RequestParam(value = "q", required = false) String query,
            @RequestParam(required = false) DocumentCategory category,
            @RequestParam(required = false) Boolean archived,
            @RequestParam(required = false) Boolean expiringSoon
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(documentService.listDocuments(
                        SecurityUtils.requireCurrentUserId(), query, category, archived, expiringSoon
                ));
    }

    @GetMapping("/{documentId}")
    public ResponseEntity<DocumentResponse> get(
            @PathVariable Long documentId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(documentService.getDocument(
                        SecurityUtils.requireCurrentUserId(), documentId, request.getRemoteAddr()
                ));
    }

    @PutMapping("/{documentId}")
    public ResponseEntity<DocumentResponse> update(
            @PathVariable Long documentId,
            @Valid @RequestBody DocumentUpdateRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(documentService.updateDocument(
                        SecurityUtils.requireCurrentUserId(), documentId, body, request.getRemoteAddr()
                ));
    }

    @GetMapping("/{documentId}/preview")
    public ResponseEntity<byte[]> preview(
            @PathVariable Long documentId,
            HttpServletRequest request
    ) {
        DecryptedDocumentPayload payload = documentService.loadDecryptedContent(
                SecurityUtils.requireCurrentUserId(), documentId, false, request.getRemoteAddr()
        );
        return buildFileResponse(payload, false);
    }

    @GetMapping("/{documentId}/download")
    public ResponseEntity<byte[]> download(
            @PathVariable Long documentId,
            HttpServletRequest request
    ) {
        DecryptedDocumentPayload payload = documentService.loadDecryptedContent(
                SecurityUtils.requireCurrentUserId(), documentId, true, request.getRemoteAddr()
        );
        return buildFileResponse(payload, true);
    }

    @GetMapping("/{documentId}/ocr")
    public ResponseEntity<DocumentOcrResponse> getOcrText(
            @PathVariable Long documentId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(documentService.getDecryptedOcrText(
                        SecurityUtils.requireCurrentUserId(), documentId, request.getRemoteAddr()
                ));
    }

    @PostMapping("/{documentId}/ocr/extract")
    public ResponseEntity<DocumentOcrResponse> rerunOcr(
            @PathVariable Long documentId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(documentService.rerunOcr(
                        SecurityUtils.requireCurrentUserId(), documentId, request.getRemoteAddr()
                ));
    }

    @PostMapping("/{documentId}/ask")
    public ResponseEntity<DocumentAskResponse> askDocument(
            @PathVariable Long documentId,
            @Valid @RequestBody DocumentAskRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(documentService.askDocumentWithAuthorization(
                        SecurityUtils.requireCurrentUserId(), documentId, body, request.getRemoteAddr()
                ));
    }

    @DeleteMapping("/{documentId}")
    public ResponseEntity<Void> delete(
            @PathVariable Long documentId,
            HttpServletRequest request
    ) {
        documentService.deleteDocument(
                SecurityUtils.requireCurrentUserId(), documentId, request.getRemoteAddr()
        );
        return ResponseEntity.noContent().build();
    }

    private ResponseEntity<byte[]> buildFileResponse(DecryptedDocumentPayload payload, boolean attachment) {
        ContentDisposition disposition = (attachment ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(payload.filename())
                .build();

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(payload.mimeType()))
                .contentLength(payload.content().length)
                .body(payload.content());
    }
}
