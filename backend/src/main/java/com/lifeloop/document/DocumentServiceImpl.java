package com.lifeloop.document;

import com.lifeloop.ai.AiProviderClient;
import com.lifeloop.ai.AiProviderClient.ProviderUnavailableException;
import com.lifeloop.audit.AuditDomainEvent;
import com.lifeloop.config.DocumentProperties;
import com.lifeloop.document.DocumentCryptoService.EncryptedPayload;
import com.lifeloop.document.DocumentDtos.*;
import com.lifeloop.document.DocumentMetadataExtractor.ExtractedMetadata;
import com.lifeloop.document.OcrService.OcrResult;
import com.lifeloop.entity.Document;
import com.lifeloop.entity.User;
import com.lifeloop.enums.AuditAction;
import com.lifeloop.enums.DocumentCategory;
import com.lifeloop.enums.OcrStatus;
import com.lifeloop.exception.AppException;
import com.lifeloop.exception.ResourceNotFoundException;
import com.lifeloop.exception.UnauthorizedException;
import com.lifeloop.repository.DocumentRepository;
import com.lifeloop.repository.UserRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DocumentServiceImpl implements DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentServiceImpl.class);
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "jpg", "jpeg", "png");
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of("application/pdf", "image/jpeg", "image/png");
    private static final int MAX_ASK_OCR_CHARS = 6_000;

    private static final String DOCUMENT_ASK_SYSTEM_PROMPT = """
            You are LIFELOOP answering a question about a single document whose extracted OCR text
            the signed-in owner explicitly authorized you to read for this one request.
            Answer concisely and accurately using ONLY the provided document text and extracted metadata.
            Keep all invoice/policy numbers, dates, and ₹ amounts exact.
            If the requested detail is not present in the document text, say so clearly. Do not invent facts.
            """;

    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;
    private final DocumentCryptoService cryptoService;
    private final DocumentStorageService storageService;
    private final OcrService ocrService;
    private final DocumentMetadataExtractor metadataExtractor;
    private final AiProviderClient aiProviderClient;
    private final DocumentProperties properties;
    private final ApplicationEventPublisher eventPublisher;

    public DocumentServiceImpl(
            DocumentRepository documentRepository,
            UserRepository userRepository,
            DocumentCryptoService cryptoService,
            DocumentStorageService storageService,
            OcrService ocrService,
            DocumentMetadataExtractor metadataExtractor,
            AiProviderClient aiProviderClient,
            DocumentProperties properties,
            ApplicationEventPublisher eventPublisher
    ) {
        this.documentRepository = documentRepository;
        this.userRepository = userRepository;
        this.cryptoService = cryptoService;
        this.storageService = storageService;
        this.ocrService = ocrService;
        this.metadataExtractor = metadataExtractor;
        this.aiProviderClient = aiProviderClient;
        this.properties = properties;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public DocumentResponse uploadDocument(
            Long userId,
            MultipartFile file,
            String displayName,
            DocumentCategory category,
            LocalDate expiryDate,
            String description,
            String ipAddress
    ) {
        if (file == null || file.isEmpty()) {
            throw new AppException("Please choose a file to upload.", HttpStatus.BAD_REQUEST);
        }
        if (file.getSize() > properties.getMaxFileSizeBytes()) {
            throw new AppException("File size exceeds the 10 MB limit.", HttpStatus.PAYLOAD_TOO_LARGE);
        }
        if (category == null) {
            throw new AppException("Document category is required.", HttpStatus.BAD_REQUEST);
        }

        String sanitizedOriginal = sanitizeFilename(file.getOriginalFilename());
        String extension = extractExtension(sanitizedOriginal);
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new AppException("Only PDF, JPG, JPEG, and PNG files are allowed.", HttpStatus.BAD_REQUEST);
        }

        String declaredMime = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT).trim();
        if (!declaredMime.isEmpty() && !ALLOWED_MIME_TYPES.contains(declaredMime)) {
            throw new AppException("Unsupported file MIME type. Upload PDF, JPG, JPEG, or PNG.", HttpStatus.BAD_REQUEST);
        }

        byte[] plaintext;
        try {
            plaintext = file.getBytes();
        } catch (IOException e) {
            throw new AppException("Could not read uploaded file.", HttpStatus.BAD_REQUEST);
        }

        // Magic-byte sniffing prevents disguised scripts/executables renamed to .pdf/.png
        String verifiedMime = verifyMagicBytes(plaintext, extension);
        if (verifiedMime == null) {
            throw new AppException("File content does not match a valid PDF, JPG, or PNG file.", HttpStatus.BAD_REQUEST);
        }

        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Authentication required."));

        byte[] dek = cryptoService.generateDek();
        String relativePath = null;
        try {
            String contentSha256 = cryptoService.sha256Hex(plaintext);
            EncryptedPayload wrappedDek = cryptoService.wrapDek(dek, userId);
            EncryptedPayload encryptedContent = cryptoService.encrypt(dek, plaintext, cryptoService.aad(userId, "content"));

            relativePath = storageService.writeEncrypted(userId, encryptedContent.ciphertext());

            // OCR failure or missing Tesseract must NEVER lose the uploaded document
            OcrResult ocrResult = runOcrSafely(plaintext, extension, verifiedMime);
            String ocrCipherB64 = null;
            String ocrNonce = null;
            if (ocrResult.extractedText() != null && !ocrResult.extractedText().isBlank()) {
                byte[] ocrBytes = ocrResult.extractedText().getBytes(StandardCharsets.UTF_8);
                try {
                    EncryptedPayload encOcr = cryptoService.encrypt(dek, ocrBytes, cryptoService.aad(userId, "ocr"));
                    ocrCipherB64 = cryptoService.toBase64(encOcr.ciphertext());
                    ocrNonce = encOcr.nonceBase64();
                } finally {
                    DocumentCryptoService.wipe(ocrBytes);
                }
            }

            Document doc = new Document();
            doc.setOwner(owner);
            doc.setDisplayName(resolveDisplayName(displayName, sanitizedOriginal));
            doc.setOriginalFilename(sanitizedOriginal);
            doc.setCategory(category);
            doc.setMimeType(verifiedMime);
            doc.setFileExtension(extension);
            doc.setFileSizeBytes(plaintext.length);
            doc.setStorageRelativePath(relativePath);
            doc.setContentSha256(contentSha256);
            doc.setWrappedDekCiphertext(cryptoService.toBase64(wrappedDek.ciphertext()));
            doc.setWrappedDekNonce(wrappedDek.nonceBase64());
            doc.setContentNonce(encryptedContent.nonceBase64());
            doc.setExpiryDate(expiryDate);
            doc.setDescription(normalizeOptional(description));
            doc.setOcrStatus(ocrResult.status());
            doc.setOcrTextCiphertext(ocrCipherB64);
            doc.setOcrTextNonce(ocrNonce);
            doc = documentRepository.save(doc);

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.DOCUMENT_UPLOADED, "Document",
                    String.valueOf(doc.getId()), ipAddress,
                    "Encrypted document uploaded (cat=" + category.name() + ", size=" + plaintext.length + ", ocr=" + ocrResult.status() + ")"
            ));
            return DocumentResponse.from(doc);
        } catch (IOException e) {
            storageService.deleteQuietly(relativePath);
            log.error("Failed writing encrypted document to storage: {}", e.getClass().getSimpleName());
            throw new AppException("Could not store encrypted document securely.", HttpStatus.INTERNAL_SERVER_ERROR);
        } catch (RuntimeException e) {
            // Roll back stored blob if DB save fails so no orphaned encrypted file remains
            storageService.deleteQuietly(relativePath);
            throw e;
        } finally {
            DocumentCryptoService.wipe(dek);
            DocumentCryptoService.wipe(plaintext);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<DocumentResponse> listDocuments(
            Long userId, String query, DocumentCategory category, Boolean archived, Boolean expiringSoon
    ) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        LocalDate today = LocalDate.now();
        LocalDate soon = today.plusDays(30);

        return documentRepository.findByOwnerIdAndDeletedFalseOrderByCreatedAtDesc(userId).stream()
                .filter(d -> archived == null || d.isArchived() == archived)
                .filter(d -> category == null || d.getCategory() == category)
                .filter(d -> !Boolean.TRUE.equals(expiringSoon)
                        || (d.getExpiryDate() != null && !d.getExpiryDate().isAfter(soon)))
                .filter(d -> q.isEmpty()
                        || d.getDisplayName().toLowerCase(Locale.ROOT).contains(q)
                        || d.getOriginalFilename().toLowerCase(Locale.ROOT).contains(q)
                        || d.getCategory().getLabel().toLowerCase(Locale.ROOT).contains(q)
                        || (d.getDescription() != null && d.getDescription().toLowerCase(Locale.ROOT).contains(q)))
                .map(DocumentResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public DocumentResponse getDocument(Long userId, Long documentId, String ipAddress) {
        return DocumentResponse.from(findOwnedOrAudit(userId, documentId, ipAddress));
    }

    @Override
    @Transactional
    public DocumentResponse updateDocument(Long userId, Long documentId, DocumentUpdateRequest request, String ipAddress) {
        Document doc = findOwnedOrAudit(userId, documentId, ipAddress);
        doc.setDisplayName(request.displayName().trim());
        doc.setCategory(request.category());
        doc.setExpiryDate(request.expiryDate());
        doc.setDescription(normalizeOptional(request.description()));
        if (request.archived() != null) doc.setArchived(request.archived());
        doc = documentRepository.save(doc);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.DOCUMENT_UPDATED, "Document",
                String.valueOf(doc.getId()), ipAddress, "Document metadata updated"
        ));
        return DocumentResponse.from(doc);
    }

    @Override
    @Transactional(readOnly = true)
    public DecryptedDocumentPayload loadDecryptedContent(Long userId, Long documentId, boolean downloadAudit, String ipAddress) {
        Document doc = findOwnedOrAudit(userId, documentId, ipAddress);
        byte[] dek = null;
        try {
            byte[] encryptedBytes = storageService.readEncrypted(doc.getStorageRelativePath());
            dek = cryptoService.unwrapDek(doc.getWrappedDekCiphertext(), doc.getWrappedDekNonce(), userId);
            byte[] plain = cryptoService.decrypt(dek, encryptedBytes, doc.getContentNonce(), cryptoService.aad(userId, "content"));

            String actualHash = cryptoService.sha256Hex(plain);
            if (!actualHash.equals(doc.getContentSha256())) {
                DocumentCryptoService.wipe(plain);
                throw new AppException("Document integrity check failed.", HttpStatus.INTERNAL_SERVER_ERROR);
            }

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId,
                    downloadAudit ? AuditAction.DOCUMENT_DOWNLOADED : AuditAction.DOCUMENT_VIEWED,
                    "Document",
                    String.valueOf(doc.getId()),
                    ipAddress,
                    downloadAudit ? "Document downloaded" : "Document previewed"
            ));
            return new DecryptedDocumentPayload(doc.getOriginalFilename(), doc.getMimeType(), plain);
        } catch (IOException e) {
            throw new AppException("Encrypted document file is unavailable in storage.", HttpStatus.NOT_FOUND);
        } catch (GeneralSecurityException e) {
            throw new AppException("Document integrity check failed. File could not be decrypted.", HttpStatus.INTERNAL_SERVER_ERROR);
        } finally {
            DocumentCryptoService.wipe(dek);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public DocumentOcrResponse getDecryptedOcrText(Long userId, Long documentId, String ipAddress) {
        Document doc = findOwnedOrAudit(userId, documentId, ipAddress);
        if (doc.getOcrTextCiphertext() == null || doc.getOcrTextNonce() == null) {
            return new DocumentOcrResponse(doc.getId(), doc.getOcrStatus(), null, ExtractedMetadata.empty());
        }

        String text = decryptOcrTextOrThrow(userId, doc);
        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.DOCUMENT_OCR_ACCESSED, "Document",
                String.valueOf(doc.getId()), ipAddress, "Decrypted OCR text accessed by owner"
        ));
        return new DocumentOcrResponse(doc.getId(), doc.getOcrStatus(), text, metadataExtractor.extract(text));
    }

    @Override
    @Transactional
    public DocumentOcrResponse rerunOcr(Long userId, Long documentId, String ipAddress) {
        Document doc = findOwnedOrAudit(userId, documentId, ipAddress);
        byte[] dek = null;
        byte[] plain = null;
        try {
            byte[] encryptedBytes = storageService.readEncrypted(doc.getStorageRelativePath());
            dek = cryptoService.unwrapDek(doc.getWrappedDekCiphertext(), doc.getWrappedDekNonce(), userId);
            plain = cryptoService.decrypt(dek, encryptedBytes, doc.getContentNonce(), cryptoService.aad(userId, "content"));

            OcrResult result = runOcrSafely(plain, doc.getFileExtension(), doc.getMimeType());
            doc.setOcrStatus(result.status());

            String extractedText = null;
            ExtractedMetadata metadata = ExtractedMetadata.empty();
            if (result.extractedText() != null && !result.extractedText().isBlank()) {
                extractedText = result.extractedText();
                metadata = metadataExtractor.extract(extractedText);
                byte[] ocrBytes = extractedText.getBytes(StandardCharsets.UTF_8);
                try {
                    EncryptedPayload encOcr = cryptoService.encrypt(dek, ocrBytes, cryptoService.aad(userId, "ocr"));
                    doc.setOcrTextCiphertext(cryptoService.toBase64(encOcr.ciphertext()));
                    doc.setOcrTextNonce(encOcr.nonceBase64());
                } finally {
                    DocumentCryptoService.wipe(ocrBytes);
                }
            } else {
                doc.setOcrTextCiphertext(null);
                doc.setOcrTextNonce(null);
            }
            documentRepository.save(doc);

            eventPublisher.publishEvent(new AuditDomainEvent(
                    userId, AuditAction.DOCUMENT_OCR_EXTRACTED, "Document",
                    String.valueOf(doc.getId()), ipAddress, "OCR re-run completed (status=" + result.status() + ")"
            ));
            return new DocumentOcrResponse(doc.getId(), doc.getOcrStatus(), extractedText, metadata);
        } catch (IOException e) {
            throw new AppException("Encrypted document file is unavailable in storage.", HttpStatus.NOT_FOUND);
        } catch (GeneralSecurityException e) {
            throw new AppException("Document integrity check failed. File could not be decrypted.", HttpStatus.INTERNAL_SERVER_ERROR);
        } finally {
            DocumentCryptoService.wipe(plain);
            DocumentCryptoService.wipe(dek);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public DocumentAskResponse askDocumentWithAuthorization(
            Long userId, Long documentId, DocumentAskRequest request, String ipAddress
    ) {
        if (request == null || !Boolean.TRUE.equals(request.authorizedToShareOcr())) {
            throw new AppException(
                    "Explicit authorization is required before sharing this document's extracted text with the AI assistant.",
                    HttpStatus.FORBIDDEN
            );
        }

        Document doc = findOwnedOrAudit(userId, documentId, ipAddress);
        if (doc.getOcrTextCiphertext() == null || doc.getOcrTextNonce() == null) {
            return new DocumentAskResponse(
                    doc.getId(),
                    "No extracted OCR text is saved for this document yet (status: " + doc.getOcrStatus()
                            + "). Run OCR extraction after installing Tesseract/Poppler to query its contents.",
                    "local",
                    false,
                    ExtractedMetadata.empty()
            );
        }

        String ocrText = decryptOcrTextOrThrow(userId, doc);
        ExtractedMetadata metadata = metadataExtractor.extract(ocrText);
        String question = request.question().trim();

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.DOCUMENT_AI_QUERY, "Document",
                String.valueOf(doc.getId()), ipAddress, "Owner-authorized AI query on OCR text"
        ));

        String deterministicAnswer = buildDeterministicDocumentAnswer(doc, question, ocrText, metadata);
        if (!aiProviderClient.isEnabled()) {
            return new DocumentAskResponse(doc.getId(), deterministicAnswer, "local", true, metadata);
        }

        String boundedText = ocrText.length() > MAX_ASK_OCR_CHARS
                ? ocrText.substring(0, MAX_ASK_OCR_CHARS)
                : ocrText;
        String prompt = "DOCUMENT TITLE: " + doc.getDisplayName()
                + "\nCATEGORY: " + doc.getCategory().getLabel()
                + "\nSAVED EXPIRY DATE: " + (doc.getExpiryDate() != null ? doc.getExpiryDate() : "None")
                + "\nEXTRACTED METADATA: docNumbers=" + metadata.documentNumbers()
                + ", dates=" + metadata.dates()
                + ", amounts=" + metadata.amounts()
                + ", suggestedExpiry=" + metadata.suggestedExpiryDate()
                + "\nDOCUMENT TEXT:\n" + boundedText
                + "\n\nQUESTION: " + question;
        try {
            String llmAnswer = aiProviderClient.generateReply(DOCUMENT_ASK_SYSTEM_PROMPT, prompt);
            if (llmAnswer == null || llmAnswer.isBlank()) {
                return new DocumentAskResponse(doc.getId(), deterministicAnswer, "local-fallback", true, metadata);
            }
            return new DocumentAskResponse(doc.getId(), llmAnswer, aiProviderClient.providerName(), true, metadata);
        } catch (ProviderUnavailableException ex) {
            log.info("AI provider unavailable for authorized document query; returning local metadata answer.");
            return new DocumentAskResponse(doc.getId(), deterministicAnswer, "local-fallback", true, metadata);
        }
    }

    @Override
    public OcrStatusResponse getOcrStatus() {
        return OcrStatusResponse.from(ocrService.getDependencyStatus());
    }

    @Override
    @Transactional
    public void deleteDocument(Long userId, Long documentId, String ipAddress) {
        Document doc = findOwnedOrAudit(userId, documentId, ipAddress);
        String storagePath = doc.getStorageRelativePath();
        doc.setDeleted(true);
        doc.setOcrTextCiphertext(null);
        doc.setOcrTextNonce(null);
        documentRepository.save(doc);

        storageService.deleteQuietly(storagePath);

        eventPublisher.publishEvent(new AuditDomainEvent(
                userId, AuditAction.DOCUMENT_DELETED, "Document",
                String.valueOf(documentId), ipAddress, "Document deleted and encrypted blob removed"
        ));
    }

    private String decryptOcrTextOrThrow(Long userId, Document doc) {
        byte[] dek = null;
        byte[] ocrPlain = null;
        try {
            dek = cryptoService.unwrapDek(doc.getWrappedDekCiphertext(), doc.getWrappedDekNonce(), userId);
            ocrPlain = cryptoService.decrypt(
                    dek,
                    cryptoService.fromBase64(doc.getOcrTextCiphertext()),
                    doc.getOcrTextNonce(),
                    cryptoService.aad(userId, "ocr")
            );
            return new String(ocrPlain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new AppException("OCR text integrity check failed.", HttpStatus.INTERNAL_SERVER_ERROR);
        } finally {
            DocumentCryptoService.wipe(ocrPlain);
            DocumentCryptoService.wipe(dek);
        }
    }

    private String buildDeterministicDocumentAnswer(
            Document doc, String question, String ocrText, ExtractedMetadata metadata
    ) {
        String qLower = question.toLowerCase(Locale.ROOT);
        if (qLower.contains("amount") || qLower.contains("total") || qLower.contains("cost") || qLower.contains("price") || qLower.contains("bill")) {
            if (!metadata.amounts().isEmpty()) {
                return "Detected amount(s) in \"" + doc.getDisplayName() + "\": " + String.join(", ", metadata.amounts()) + ".";
            }
        }
        if (qLower.contains("expir") || qLower.contains("due") || qLower.contains("valid")) {
            if (doc.getExpiryDate() != null) {
                return "\"" + doc.getDisplayName() + "\" has a saved expiry date of " + doc.getExpiryDate() + ".";
            }
            if (metadata.suggestedExpiryDate() != null) {
                return "I detected a possible expiry/due date of " + metadata.suggestedExpiryDate()
                        + " in \"" + doc.getDisplayName() + "\". Confirm and save it if correct.";
            }
        }
        if (qLower.contains("number") || qLower.contains("invoice") || qLower.contains("policy") || qLower.contains("ref")) {
            if (!metadata.documentNumbers().isEmpty()) {
                return "Detected reference/document number(s): " + String.join(", ", metadata.documentNumbers()) + ".";
            }
        }
        if (qLower.contains("date")) {
            if (!metadata.dates().isEmpty()) {
                return "Detected date(s) in \"" + doc.getDisplayName() + "\": " + String.join(", ", metadata.dates()) + ".";
            }
        }

        // Line-level keyword match fallback
        String[] keywords = qLower.replaceAll("[^a-z0-9\\s]", " ").split("\\s+");
        for (String line : ocrText.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            String lineLower = trimmed.toLowerCase(Locale.ROOT);
            for (String kw : keywords) {
                if (kw.length() >= 4 && lineLower.contains(kw)) {
                    return "From \"" + doc.getDisplayName() + "\": "
                            + (trimmed.length() > 260 ? trimmed.substring(0, 260) + "…" : trimmed);
                }
            }
        }

        StringBuilder sb = new StringBuilder("Here is what was extracted from \"").append(doc.getDisplayName()).append("\": ");
        if (!metadata.documentNumbers().isEmpty()) sb.append("Doc # ").append(String.join(", ", metadata.documentNumbers())).append(". ");
        if (!metadata.amounts().isEmpty()) sb.append("Amounts: ").append(String.join(", ", metadata.amounts())).append(". ");
        if (!metadata.dates().isEmpty()) sb.append("Dates: ").append(String.join(", ", metadata.dates())).append(". ");
        if (metadata.suggestedExpiryDate() != null) sb.append("Possible expiry/due date: ").append(metadata.suggestedExpiryDate()).append(".");
        if (metadata.documentNumbers().isEmpty() && metadata.amounts().isEmpty() && metadata.dates().isEmpty()) {
            String preview = ocrText.replaceAll("\\s+", " ").trim();
            sb.append(preview.length() > 220 ? preview.substring(0, 220) + "…" : preview);
        }
        return sb.toString().trim();
    }

    private OcrResult runOcrSafely(byte[] content, String ext, String mime) {
        try {
            return ocrService.extractText(content, ext, mime);
        } catch (Exception e) {
            log.warn("OCR extraction failed safely: {}", e.getClass().getSimpleName());
            return new OcrResult(OcrStatus.FAILED, null);
        }
    }

    private Document findOwnedOrAudit(Long userId, Long documentId, String ipAddress) {
        return documentRepository.findByIdAndOwnerIdAndDeletedFalse(documentId, userId)
                .orElseThrow(() -> {
                    eventPublisher.publishEvent(new AuditDomainEvent(
                            userId, AuditAction.UNAUTHORIZED_ACCESS_ATTEMPT, "Document",
                            String.valueOf(documentId), ipAddress, "Document not found or not owned by caller"
                    ));
                    return new ResourceNotFoundException("Document not found.");
                });
    }

    private static String verifyMagicBytes(byte[] bytes, String ext) {
        if (bytes.length < 4) return null;
        if ("pdf".equals(ext)) {
            if (bytes[0] == 0x25 && bytes[1] == 0x50 && bytes[2] == 0x44 && bytes[3] == 0x46) {
                return "application/pdf";
            }
            return null;
        }
        if ("jpg".equals(ext) || "jpeg".equals(ext)) {
            if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
                return "image/jpeg";
            }
            return null;
        }
        if ("png".equals(ext)) {
            if (bytes.length >= 8
                    && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47
                    && bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A) {
                return "image/png";
            }
            return null;
        }
        return null;
    }

    private static String sanitizeFilename(String original) {
        if (original == null || original.isBlank()) return "document";
        String base = original.replace("\\", "/");
        int lastSlash = base.lastIndexOf('/');
        if (lastSlash >= 0) base = base.substring(lastSlash + 1);
        base = base.replaceAll("[\\r\\n\\t\\x00]", "").replaceAll("[^a-zA-Z0-9._\\- ]", "_").trim();
        if (base.isEmpty() || base.equals(".") || base.equals("..")) return "document";
        return base.length() > 180 ? base.substring(base.length() - 180) : base;
    }

    private static String extractExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) return "";
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String resolveDisplayName(String requested, String fallbackFilename) {
        if (requested != null && !requested.isBlank()) {
            String trimmed = requested.trim();
            return trimmed.length() > 200 ? trimmed.substring(0, 200) : trimmed;
        }
        int dot = fallbackFilename.lastIndexOf('.');
        return dot > 0 ? fallbackFilename.substring(0, dot) : fallbackFilename;
    }

    private static String normalizeOptional(String v) {
        if (v == null || v.isBlank()) return null;
        return v.trim();
    }
}
