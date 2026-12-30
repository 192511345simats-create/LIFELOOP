package com.lifeloop.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "lifeloop.documents")
public class DocumentProperties {

    private String encryptionKey = "";
    private String storageRoot = "./storage/documents";
    private long maxFileSizeBytes = 10_485_760L; // 10 MB
    private boolean ocrEnabled = true;
    private String tesseractPath = "tesseract";
    private String pdftotextPath = "pdftotext";
    private String pdftoppmPath = "pdftoppm";
    private String ocrLanguages = "eng";
    private int pdfMaxOcrPages = 5;
    private long ocrTimeoutSeconds = 25;

    public String getEncryptionKey() { return encryptionKey; }
    public void setEncryptionKey(String encryptionKey) { this.encryptionKey = encryptionKey; }
    public String getStorageRoot() { return storageRoot; }
    public void setStorageRoot(String storageRoot) { this.storageRoot = storageRoot; }
    public long getMaxFileSizeBytes() { return maxFileSizeBytes; }
    public void setMaxFileSizeBytes(long maxFileSizeBytes) { this.maxFileSizeBytes = maxFileSizeBytes; }
    public boolean isOcrEnabled() { return ocrEnabled; }
    public void setOcrEnabled(boolean ocrEnabled) { this.ocrEnabled = ocrEnabled; }
    public String getTesseractPath() { return tesseractPath; }
    public void setTesseractPath(String tesseractPath) { this.tesseractPath = tesseractPath; }
    public String getPdftotextPath() { return pdftotextPath; }
    public void setPdftotextPath(String pdftotextPath) { this.pdftotextPath = pdftotextPath; }
    public String getPdftoppmPath() { return pdftoppmPath; }
    public void setPdftoppmPath(String pdftoppmPath) { this.pdftoppmPath = pdftoppmPath; }
    public String getOcrLanguages() { return ocrLanguages; }
    public void setOcrLanguages(String ocrLanguages) { this.ocrLanguages = ocrLanguages; }
    public int getPdfMaxOcrPages() { return pdfMaxOcrPages; }
    public void setPdfMaxOcrPages(int pdfMaxOcrPages) { this.pdfMaxOcrPages = pdfMaxOcrPages; }
    public long getOcrTimeoutSeconds() { return ocrTimeoutSeconds; }
    public void setOcrTimeoutSeconds(long ocrTimeoutSeconds) { this.ocrTimeoutSeconds = ocrTimeoutSeconds; }
}
