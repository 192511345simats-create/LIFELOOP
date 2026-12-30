package com.lifeloop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeloop.config.DocumentProperties;
import com.lifeloop.document.DocumentCryptoService;
import com.lifeloop.document.DocumentCryptoService.EncryptedPayload;
import com.lifeloop.document.DocumentStorageService;
import com.lifeloop.document.OcrService.OcrResult;
import com.lifeloop.document.TesseractOcrService;
import com.lifeloop.entity.Document;
import com.lifeloop.enums.OcrStatus;
import com.lifeloop.repository.DocumentRepository;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DocumentIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DocumentRepository documentRepository;

    @Autowired
    private DocumentStorageService storageService;

    @Autowired
    private DocumentCryptoService cryptoService;

    private byte[] samplePdf(String marker) {
        return ("%PDF-1.4\n1 0 obj\n<< /Title (" + marker + ") >>\nendobj\n%%EOF").getBytes(StandardCharsets.UTF_8);
    }

    private byte[] samplePng() {
        return new byte[] {
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
        };
    }

    private Cookie registerAndLogin(String prefix) throws Exception {
        String email = prefix + "+" + UUID.randomUUID().toString().substring(0, 8) + "@lifeloop.local";
        String password = "DocUserPass#2026!";

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", prefix + " User",
                                "email", email,
                                "password", password
                        ))))
                .andExpect(status().isCreated());

        return mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password,
                                "rememberMe", false
                        ))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("LIFELOOP_SESSION");
    }

    @Test
    void uploadEncryptsOnDiskDecryptsOnDownloadValidatesContentAndCleansUpOnDelete() throws Exception {
        mockMvc.perform(get("/api/documents")).andExpect(status().isUnauthorized());

        Cookie alice = registerAndLogin("doc-flow");
        String pdfMarker = "Electricity Bill Dec 2026 SECRET-REF-99";
        byte[] pdfBytes = samplePdf(pdfMarker);
        byte[] expectedPdfBytes = pdfBytes.clone();

        // Reject unsupported file extension (.exe)
        MockMultipartFile exeFile = new MockMultipartFile("file", "malware.exe", "application/octet-stream", "MZfake".getBytes());
        mockMvc.perform(multipart("/api/documents")
                        .file(exeFile)
                        .param("category", "OTHER")
                        .with(csrf()).cookie(alice))
                .andExpect(status().isBadRequest());

        // Reject file exceeding 10 MB limit (413 Payload Too Large)
        byte[] oversized = new byte[10 * 1024 * 1024 + 1024];
        oversized[0] = 0x25; oversized[1] = 0x50; oversized[2] = 0x44; oversized[3] = 0x46;
        MockMultipartFile bigPdf = new MockMultipartFile("file", "huge.pdf", "application/pdf", oversized);
        mockMvc.perform(multipart("/api/documents")
                        .file(bigPdf)
                        .param("category", "OTHER")
                        .with(csrf()).cookie(alice))
                .andExpect(status().isPayloadTooLarge());

        // Reject spoofed file content (plain text renamed to .pdf)
        MockMultipartFile fakePdf = new MockMultipartFile("file", "fake.pdf", "application/pdf", "not actually a pdf file".getBytes());
        mockMvc.perform(multipart("/api/documents")
                        .file(fakePdf)
                        .param("category", "BILLS_AND_RECEIPTS")
                        .with(csrf()).cookie(alice))
                .andExpect(status().isBadRequest());

        // Upload valid PDF with path-traversal filename attempt -> safely sanitized!
        MockMultipartFile goodPdf = new MockMultipartFile(
                "file", "../../evil/electricity-bill.pdf", "application/pdf", pdfBytes
        );
        MvcResult uploadRes = mockMvc.perform(multipart("/api/documents")
                        .file(goodPdf)
                        .param("displayName", "Electricity Bill Dec 2026")
                        .param("category", "BILLS_AND_RECEIPTS")
                        .param("description", "Monthly EB bill")
                        .with(csrf()).cookie(alice))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.originalFilename").value("electricity-bill.pdf"))
                .andExpect(jsonPath("$.mimeType").value("application/pdf"))
                .andExpect(jsonPath("$.ocrStatus").value("DISABLED"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();

        long docId = objectMapper.readTree(uploadRes.getResponse().getContentAsString()).path("id").asLong();
        Document stored = documentRepository.findById(docId).orElseThrow();

        // Storage path is strictly confined inside storageRoot (no traversal)
        assertThat(stored.getStorageRelativePath()).doesNotContain("..").endsWith(".enc");
        Path diskFile = storageService.resolveSafe(stored.getStorageRelativePath());
        assertThat(Files.exists(diskFile)).isTrue();

        // On-disk bytes MUST be encrypted (cannot start with %PDF- or contain plaintext marker)
        byte[] diskBytes = Files.readAllBytes(diskFile);
        assertThat(new String(diskBytes, StandardCharsets.ISO_8859_1))
                .doesNotContain("%PDF-")
                .doesNotContain("SECRET-REF-99");

        // Download decrypts to exact original bytes
        MvcResult dlRes = mockMvc.perform(get("/api/documents/" + docId + "/download").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().contentType("application/pdf"))
                .andReturn();
        assertThat(dlRes.getResponse().getContentAsByteArray()).isEqualTo(expectedPdfBytes);

        // Upload valid PNG with identical display name -> different unique nonce & storage path
        MockMultipartFile pngFile = new MockMultipartFile("file", "insurance.png", "image/png", samplePng());
        String expiry = LocalDate.now().plusMonths(6).toString();
        MvcResult pngRes = mockMvc.perform(multipart("/api/documents")
                        .file(pngFile)
                        .param("displayName", "Car Insurance Policy")
                        .param("category", "INSURANCE")
                        .param("expiryDate", expiry)
                        .with(csrf()).cookie(alice))
                .andExpect(status().isCreated())
                .andReturn();
        long insId = objectMapper.readTree(pngRes.getResponse().getContentAsString()).path("id").asLong();
        Document insStored = documentRepository.findById(insId).orElseThrow();
        assertThat(insStored.getContentNonce()).isNotEqualTo(stored.getContentNonce());

        // Update metadata
        mockMvc.perform(put("/api/documents/" + docId)
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "displayName", "Electricity Bill Updated",
                                "category", "BILLS_AND_RECEIPTS",
                                "description", "Paid via UPI",
                                "archived", false
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Electricity Bill Updated"));

        // Tamper encrypted file on disk -> GCM tag check MUST fail
        diskBytes[0] = (byte) (diskBytes[0] ^ 0xFF);
        Files.write(diskFile, diskBytes);
        mockMvc.perform(get("/api/documents/" + docId + "/download").cookie(alice))
                .andExpect(status().isInternalServerError());

        // Delete removes encrypted blob from disk and hides document
        mockMvc.perform(delete("/api/documents/" + docId).with(csrf()).cookie(alice))
                .andExpect(status().isNoContent());
        assertThat(Files.exists(diskFile)).isFalse();
        mockMvc.perform(get("/api/documents/" + docId).cookie(alice))
                .andExpect(status().isNotFound());
    }

    @Test
    void enforcesCrossUserIsolationAndAiDocumentQueries() throws Exception {
        Cookie alice = registerAndLogin("doc-ai-a");
        Cookie bob = registerAndLogin("doc-ai-b");

        String expiry = LocalDate.now().plusDays(45).toString();
        MockMultipartFile insPdf = new MockMultipartFile("file", "health-insurance.pdf", "application/pdf", samplePdf("INS"));
        MvcResult insRes = mockMvc.perform(multipart("/api/documents")
                        .file(insPdf)
                        .param("displayName", "Health Insurance 2026")
                        .param("category", "INSURANCE")
                        .param("expiryDate", expiry)
                        .with(csrf()).cookie(alice))
                .andExpect(status().isCreated())
                .andReturn();
        long aliceDocId = objectMapper.readTree(insRes.getResponse().getContentAsString()).path("id").asLong();

        MockMultipartFile eduPdf = new MockMultipartFile("file", "degree.pdf", "application/pdf", samplePdf("EDU"));
        mockMvc.perform(multipart("/api/documents")
                        .file(eduPdf)
                        .param("displayName", "BTech Degree Certificate")
                        .param("category", "EDUCATION_CERTIFICATES")
                        .with(csrf()).cookie(alice))
                .andExpect(status().isCreated());

        // Cross-user isolation: Bob gets empty list & 404 on every endpoint
        mockMvc.perform(get("/api/documents").cookie(bob))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/documents/" + aliceDocId).cookie(bob)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/documents/" + aliceDocId + "/preview").cookie(bob)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/documents/" + aliceDocId + "/download").cookie(bob)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/documents/" + aliceDocId + "/ocr").cookie(bob)).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/documents/" + aliceDocId).with(csrf()).cookie(bob)).andExpect(status().isNotFound());

        // AI query: "When does my insurance expire?" -> Alice gets exact date
        MvcResult aiExp = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "When does my insurance expire?",
                                "source", "text"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intent").value("DOCUMENT_EXPIRY"))
                .andExpect(jsonPath("$.moduleReady").value(true))
                .andReturn();
        assertThat(aiExp.getResponse().getContentAsString()).contains(expiry).contains("Health Insurance 2026");

        // AI query: Bob MUST NOT learn Alice's insurance expiry
        MvcResult bobExp = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(bob)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "message", "When does my insurance expire?",
                                "source", "voice"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(bobExp.getResponse().getContentAsString()).doesNotContain("Health Insurance 2026").doesNotContain(expiry);

        // AI query: "Show my education certificates."
        MvcResult aiEdu = mockMvc.perform(post("/api/assistant/message")
                        .with(csrf()).cookie(alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", "Show my education certificates."))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.module").value("DOCUMENTS"))
                .andReturn();
        assertThat(aiEdu.getResponse().getContentAsString()).contains("BTech Degree Certificate");
    }

    @Test
    void ocrGracefullyHandlesUnavailableEngineAndRoundTripsEncryptedOcrText() throws Exception {
        DocumentProperties props = new DocumentProperties();
        props.setOcrEnabled(true);
        props.setTesseractPath("nonexistent-tesseract-binary-for-test");
        props.setPdftotextPath("nonexistent-pdftotext-binary-for-test");
        props.setPdftoppmPath("nonexistent-pdftoppm-binary-for-test");
        TesseractOcrService ocrService = new TesseractOcrService(props);

        // Missing binary -> UNAVAILABLE (never throws)
        OcrResult imgResult = ocrService.extractText(samplePng(), "png", "image/png");
        assertThat(imgResult.status()).isEqualTo(OcrStatus.UNAVAILABLE);
        assertThat(imgResult.extractedText()).isNull();

        // PDF -> UNAVAILABLE (requires rasterizer)
        OcrResult pdfResult = ocrService.extractText(samplePdf("X"), "pdf", "application/pdf");
        assertThat(pdfResult.status()).isEqualTo(OcrStatus.UNAVAILABLE);

        // Verify OCR text round-trips securely with AES-256-GCM + AAD
        Cookie alice = registerAndLogin("doc-ocr");
        MockMultipartFile pngFile = new MockMultipartFile("file", "bill.png", "image/png", samplePng());
        MvcResult uploadRes = mockMvc.perform(multipart("/api/documents")
                        .file(pngFile)
                        .param("displayName", "EB Receipt Scan")
                        .param("category", "BILLS_AND_RECEIPTS")
                        .with(csrf()).cookie(alice))
                .andExpect(status().isCreated())
                .andReturn();
        long docId = objectMapper.readTree(uploadRes.getResponse().getContentAsString()).path("id").asLong();

        Document doc = documentRepository.findById(docId).orElseThrow();
        Long ownerId = doc.getOwner().getId();
        byte[] dek = cryptoService.unwrapDek(doc.getWrappedDekCiphertext(), doc.getWrappedDekNonce(), ownerId);
        String sampleText = "TNEB Bill Consumer #12345 Amount Rs. 850.00";
        EncryptedPayload encOcr = cryptoService.encrypt(
                dek, sampleText.getBytes(StandardCharsets.UTF_8), cryptoService.aad(ownerId, "ocr")
        );
        doc.setOcrStatus(OcrStatus.COMPLETED);
        doc.setOcrTextCiphertext(cryptoService.toBase64(encOcr.ciphertext()));
        doc.setOcrTextNonce(encOcr.nonceBase64());
        documentRepository.save(doc);

        // Ordinary list API MUST NOT expose extracted OCR text
        MvcResult listRes = mockMvc.perform(get("/api/documents").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].hasOcrText").value(true))
                .andReturn();
        assertThat(listRes.getResponse().getContentAsString()).doesNotContain("Consumer #12345");

        // Owner OCR endpoint decrypts cleanly and returns extracted metadata
        mockMvc.perform(get("/api/documents/" + docId + "/ocr").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.ocrStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.extractedText").value(sampleText))
                .andExpect(jsonPath("$.metadata.amounts[0]").value("₹850.00"));

        // OCR status endpoint requires auth and reports structured status
        mockMvc.perform(get("/api/documents/ocr/status")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/documents/ocr/status").cookie(alice))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.installInstructions").isNotEmpty());

        // Ask endpoint MUST reject when explicit authorization is false (privacy guardrail)
        mockMvc.perform(post("/api/documents/" + docId + "/ask")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "What is the total amount?",
                                "authorizedToShareOcr", false
                        ))))
                .andExpect(status().isForbidden());

        // Ask endpoint succeeds ONLY with explicit owner authorization
        mockMvc.perform(post("/api/documents/" + docId + "/ask")
                        .with(csrf()).cookie(alice).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "What is the total amount?",
                                "authorizedToShareOcr", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.usedOcrText").value(true))
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("850.00")));

        // Cross-user isolation on /ocr/extract and /ask
        Cookie bob = registerAndLogin("doc-ocr-bob");
        mockMvc.perform(post("/api/documents/" + docId + "/ocr/extract").with(csrf()).cookie(bob))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/documents/" + docId + "/ask")
                        .with(csrf()).cookie(bob).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "What is the total amount?",
                                "authorizedToShareOcr", true
                        ))))
                .andExpect(status().isNotFound());

        // Owner re-run OCR endpoint works cleanly (test profile has ocrEnabled=false -> DISABLED, never crashes)
        mockMvc.perform(post("/api/documents/" + docId + "/ocr/extract").with(csrf()).cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ocrStatus").value("DISABLED"));
    }
}
