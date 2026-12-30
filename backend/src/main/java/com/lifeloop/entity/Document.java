package com.lifeloop.entity;

import com.lifeloop.enums.DocumentCategory;
import com.lifeloop.enums.OcrStatus;
import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "documents")
public class Document extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(name = "display_name", nullable = false, length = 200)
    private String displayName;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 40)
    private DocumentCategory category;

    @Column(name = "mime_type", nullable = false, length = 100)
    private String mimeType;

    @Column(name = "file_extension", nullable = false, length = 16)
    private String fileExtension;

    @Column(name = "file_size_bytes", nullable = false)
    private long fileSizeBytes;

    @Column(name = "storage_relative_path", nullable = false, unique = true, length = 255)
    private String storageRelativePath;

    @Column(name = "content_sha256", nullable = false, length = 64)
    private String contentSha256;

    @Column(name = "wrapped_dek_ciphertext", nullable = false, length = 255)
    private String wrappedDekCiphertext;

    @Column(name = "wrapped_dek_nonce", nullable = false, length = 64)
    private String wrappedDekNonce;

    @Column(name = "content_nonce", nullable = false, length = 64)
    private String contentNonce;

    @Column(name = "expiry_date")
    private LocalDate expiryDate;

    @Column(name = "description", length = 500)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "ocr_status", nullable = false, length = 30)
    private OcrStatus ocrStatus = OcrStatus.PENDING;

    @Column(name = "ocr_text_ciphertext", columnDefinition = "LONGTEXT")
    private String ocrTextCiphertext;

    @Column(name = "ocr_text_nonce", length = 64)
    private String ocrTextNonce;

    @Column(name = "archived", nullable = false)
    private boolean archived = false;

    @Column(name = "deleted", nullable = false)
    private boolean deleted = false;

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getOriginalFilename() { return originalFilename; }
    public void setOriginalFilename(String originalFilename) { this.originalFilename = originalFilename; }
    public DocumentCategory getCategory() { return category; }
    public void setCategory(DocumentCategory category) { this.category = category; }
    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }
    public String getFileExtension() { return fileExtension; }
    public void setFileExtension(String fileExtension) { this.fileExtension = fileExtension; }
    public long getFileSizeBytes() { return fileSizeBytes; }
    public void setFileSizeBytes(long fileSizeBytes) { this.fileSizeBytes = fileSizeBytes; }
    public String getStorageRelativePath() { return storageRelativePath; }
    public void setStorageRelativePath(String storageRelativePath) { this.storageRelativePath = storageRelativePath; }
    public String getContentSha256() { return contentSha256; }
    public void setContentSha256(String contentSha256) { this.contentSha256 = contentSha256; }
    public String getWrappedDekCiphertext() { return wrappedDekCiphertext; }
    public void setWrappedDekCiphertext(String wrappedDekCiphertext) { this.wrappedDekCiphertext = wrappedDekCiphertext; }
    public String getWrappedDekNonce() { return wrappedDekNonce; }
    public void setWrappedDekNonce(String wrappedDekNonce) { this.wrappedDekNonce = wrappedDekNonce; }
    public String getContentNonce() { return contentNonce; }
    public void setContentNonce(String contentNonce) { this.contentNonce = contentNonce; }
    public LocalDate getExpiryDate() { return expiryDate; }
    public void setExpiryDate(LocalDate expiryDate) { this.expiryDate = expiryDate; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public OcrStatus getOcrStatus() { return ocrStatus; }
    public void setOcrStatus(OcrStatus ocrStatus) { this.ocrStatus = ocrStatus; }
    public String getOcrTextCiphertext() { return ocrTextCiphertext; }
    public void setOcrTextCiphertext(String ocrTextCiphertext) { this.ocrTextCiphertext = ocrTextCiphertext; }
    public String getOcrTextNonce() { return ocrTextNonce; }
    public void setOcrTextNonce(String ocrTextNonce) { this.ocrTextNonce = ocrTextNonce; }
    public boolean isArchived() { return archived; }
    public void setArchived(boolean archived) { this.archived = archived; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
}
