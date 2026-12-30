package com.lifeloop.document;

import com.lifeloop.config.DocumentProperties;
import com.lifeloop.enums.OcrStatus;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Free local Tesseract OCR & Poppler PDF extraction adapter.
 * - Uses ProcessBuilder with explicit argument arrays (zero shell interpolation).
 * - Supports PNG/JPG/JPEG via Tesseract OCR.
 * - Supports digital PDFs via Poppler `pdftotext`, falling back to `pdftoppm` + Tesseract for scanned PDFs.
 * - Cleans up all temporary files and directories in finally blocks.
 * - Drains stdout/stderr safely to prevent Windows pipe buffer deadlocks.
 * - Gracefully reports UNAVAILABLE when local binaries are not installed.
 */
@Service
public class TesseractOcrService implements OcrService {

    private static final Logger log = LoggerFactory.getLogger(TesseractOcrService.class);
    private static final int MAX_EXTRACTED_CHARS = 50_000;
    private static final int PROBE_TIMEOUT_SECONDS = 5;

    private final DocumentProperties properties;

    public TesseractOcrService(DocumentProperties properties) {
        this.properties = properties;
    }

    @Override
    public OcrDependencyStatus getDependencyStatus() {
        boolean enabled = properties.isOcrEnabled();
        String tessBin = resolveExecutable(properties.getTesseractPath(), "tesseract", defaultTesseractCandidates());
        String pdfTextBin = resolveExecutable(properties.getPdftotextPath(), "pdftotext", defaultPopplerCandidates("pdftotext.exe"));
        String pdfPpmBin = resolveExecutable(properties.getPdftoppmPath(), "pdftoppm", defaultPopplerCandidates("pdftoppm.exe"));

        boolean tessOk = enabled && probeBinary(tessBin, "--version");
        boolean pdfTextOk = enabled && probeBinary(pdfTextBin, "-v");
        boolean pdfPpmOk = enabled && probeBinary(pdfPpmBin, "-v");

        String instructions = buildInstructions(enabled, tessOk, pdfTextOk, pdfPpmOk);
        return new OcrDependencyStatus(
                enabled,
                tessOk,
                tessBin,
                pdfTextOk,
                pdfTextBin,
                pdfPpmOk,
                pdfPpmBin,
                sanitizeLanguages(properties.getOcrLanguages()),
                instructions
        );
    }

    @Override
    public OcrResult extractText(byte[] content, String fileExtension, String mimeType) {
        if (!properties.isOcrEnabled()) {
            return new OcrResult(OcrStatus.DISABLED, null);
        }
        if (content == null || content.length == 0) {
            return new OcrResult(OcrStatus.NO_TEXT_FOUND, null);
        }

        String safeExt = (fileExtension == null ? "" : fileExtension).replaceAll("[^a-zA-Z0-9]", "").toLowerCase();
        if ("pdf".equals(safeExt)) {
            return extractPdfText(content);
        }
        return extractImageText(content, safeExt.isEmpty() ? "png" : safeExt);
    }

    private OcrResult extractImageText(byte[] content, String safeExt) {
        String tessBin = resolveExecutable(properties.getTesseractPath(), "tesseract", defaultTesseractCandidates());
        Path tempInput = null;
        try {
            tempInput = Files.createTempFile("lifeloop-ocr-", "." + safeExt);
            Files.write(tempInput, content);
            return runTesseractOnFile(tessBin, tempInput);
        } catch (IOException e) {
            log.info("Tesseract OCR binary unavailable ({}); document saved without OCR.", e.getClass().getSimpleName());
            return new OcrResult(OcrStatus.UNAVAILABLE, null);
        } finally {
            deleteQuietly(tempInput);
        }
    }

    private OcrResult extractPdfText(byte[] content) {
        String pdfTextBin = resolveExecutable(properties.getPdftotextPath(), "pdftotext", defaultPopplerCandidates("pdftotext.exe"));
        String pdfPpmBin = resolveExecutable(properties.getPdftoppmPath(), "pdftoppm", defaultPopplerCandidates("pdftoppm.exe"));
        String tessBin = resolveExecutable(properties.getTesseractPath(), "tesseract", defaultTesseractCandidates());

        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("lifeloop-pdf-ocr-");
            Path tempPdf = tempDir.resolve("document.pdf");
            Files.write(tempPdf, content);

            // Step 1: Fast digital PDF text extraction via Poppler pdftotext
            boolean pdfTextTried = false;
            try {
                ExecResult res = exec(
                        List.of(pdfTextBin, "-layout", "-enc", "UTF-8", tempPdf.toAbsolutePath().toString(), "-"),
                        Math.max(5, properties.getOcrTimeoutSeconds())
                );
                pdfTextTried = true;
                if (res.exitCode == 0 && res.stdout != null && !res.stdout.isBlank()) {
                    return new OcrResult(OcrStatus.COMPLETED, truncate(res.stdout.trim()));
                }
            } catch (IOException unavailable) {
                log.info("Poppler pdftotext unavailable ({}); trying scanned PDF fallback.", unavailable.getClass().getSimpleName());
            }

            // Step 2: Scanned PDF rasterization via Poppler pdftoppm -> Tesseract OCR
            int maxPages = Math.max(1, Math.min(20, properties.getPdfMaxOcrPages()));
            Path outPrefix = tempDir.resolve("page");
            boolean ppmTried = false;
            try {
                ExecResult ppmRes = exec(
                        List.of(pdfPpmBin, "-png", "-r", "200", "-f", "1", "-l", String.valueOf(maxPages),
                                tempPdf.toAbsolutePath().toString(), outPrefix.toAbsolutePath().toString()),
                        Math.max(10, properties.getOcrTimeoutSeconds())
                );
                ppmTried = true;
                if (ppmRes.exitCode != 0) {
                    log.warn("pdftoppm exited with code {}", ppmRes.exitCode);
                    return new OcrResult(OcrStatus.FAILED, null);
                }
            } catch (IOException unavailable) {
                log.info("Poppler pdftoppm unavailable ({}); cannot rasterize scanned PDF.", unavailable.getClass().getSimpleName());
                return new OcrResult(pdfTextTried ? OcrStatus.NO_TEXT_FOUND : OcrStatus.UNAVAILABLE, null);
            }

            List<Path> renderedPages;
            try (Stream<Path> stream = Files.list(tempDir)) {
                renderedPages = stream
                        .filter(p -> p.getFileName().toString().startsWith("page") && p.getFileName().toString().endsWith(".png"))
                        .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                        .toList();
            }
            if (renderedPages.isEmpty()) {
                return new OcrResult(ppmTried ? OcrStatus.NO_TEXT_FOUND : OcrStatus.UNAVAILABLE, null);
            }

            StringBuilder combined = new StringBuilder();
            boolean anyTessUnavailable = false;
            for (int i = 0; i < renderedPages.size(); i++) {
                OcrResult pageRes = runTesseractOnFile(tessBin, renderedPages.get(i));
                if (pageRes.status() == OcrStatus.UNAVAILABLE) {
                    anyTessUnavailable = true;
                    break;
                }
                if (pageRes.status() == OcrStatus.COMPLETED && pageRes.extractedText() != null && !pageRes.extractedText().isBlank()) {
                    if (!combined.isEmpty()) combined.append("\n\n");
                    if (renderedPages.size() > 1) {
                        combined.append("--- Page ").append(i + 1).append(" ---\n");
                    }
                    combined.append(pageRes.extractedText().trim());
                    if (combined.length() >= MAX_EXTRACTED_CHARS) break;
                }
            }

            if (anyTessUnavailable) {
                return new OcrResult(OcrStatus.UNAVAILABLE, null);
            }
            String text = combined.toString().trim();
            if (text.isEmpty()) {
                return new OcrResult(OcrStatus.NO_TEXT_FOUND, null);
            }
            return new OcrResult(OcrStatus.COMPLETED, truncate(text));
        } catch (IOException e) {
            log.warn("PDF OCR temp storage error: {}", e.getClass().getSimpleName());
            return new OcrResult(OcrStatus.FAILED, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new OcrResult(OcrStatus.FAILED, null);
        } finally {
            deleteDirectoryQuietly(tempDir);
        }
    }

    private OcrResult runTesseractOnFile(String tessBin, Path imageFile) {
        String langs = sanitizeLanguages(properties.getOcrLanguages());
        try {
            ExecResult res = exec(
                    List.of(tessBin, imageFile.toAbsolutePath().toString(), "stdout", "-l", langs),
                    Math.max(5, properties.getOcrTimeoutSeconds())
            );
            if (res.timedOut) {
                log.warn("Tesseract OCR timed out after {}s", properties.getOcrTimeoutSeconds());
                return new OcrResult(OcrStatus.FAILED, null);
            }
            if (res.exitCode != 0) {
                log.warn("Tesseract OCR exited with code {}", res.exitCode);
                return new OcrResult(OcrStatus.FAILED, null);
            }
            String text = res.stdout == null ? "" : res.stdout.trim();
            if (text.isEmpty()) {
                return new OcrResult(OcrStatus.NO_TEXT_FOUND, null);
            }
            return new OcrResult(OcrStatus.COMPLETED, truncate(text));
        } catch (IOException e) {
            log.info("Tesseract OCR binary unavailable ({}); document saved without OCR.", e.getClass().getSimpleName());
            return new OcrResult(OcrStatus.UNAVAILABLE, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new OcrResult(OcrStatus.FAILED, null);
        }
    }

    private boolean probeBinary(String executable, String versionFlag) {
        try {
            ExecResult res = exec(List.of(executable, versionFlag), PROBE_TIMEOUT_SECONDS);
            return !res.timedOut && res.exitCode == 0;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return false;
        }
    }

    private record ExecResult(int exitCode, String stdout, boolean timedOut) {}

    private ExecResult exec(List<String> command, long timeoutSeconds) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(false);
        Process process = pb.start();

        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        Thread outThread = new Thread(() -> drain(process.getInputStream(), outBuf), "ocr-stdout");
        Thread errThread = new Thread(() -> drain(process.getErrorStream(), null), "ocr-stderr");
        outThread.setDaemon(true);
        errThread.setDaemon(true);
        outThread.start();
        errThread.start();

        boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            outThread.join(1000);
            errThread.join(1000);
            return new ExecResult(-1, null, true);
        }
        outThread.join(2000);
        errThread.join(2000);
        return new ExecResult(process.exitValue(), outBuf.toString(StandardCharsets.UTF_8), false);
    }

    private static void drain(InputStream in, ByteArrayOutputStream sink) {
        byte[] buf = new byte[4096];
        int n;
        try {
            while ((n = in.read(buf)) != -1) {
                if (sink != null && sink.size() < MAX_EXTRACTED_CHARS * 4) {
                    sink.write(buf, 0, n);
                }
            }
        } catch (IOException ignored) {}
    }

    private static String resolveExecutable(String configured, String defaultName, List<Path> fallbackCandidates) {
        String value = configured == null ? defaultName : configured.trim();
        if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\""))
                || (value.startsWith("'") && value.endsWith("'")))) {
            value = value.substring(1, value.length() - 1).trim();
        }
        if (value.isEmpty()) value = defaultName;
        // Only auto-check well-known Windows install locations when user left the default bare command name
        if (value.equalsIgnoreCase(defaultName)) {
            for (Path candidate : fallbackCandidates) {
                if (candidate != null && Files.isRegularFile(candidate)) {
                    return candidate.toAbsolutePath().toString();
                }
            }
        }
        if (value.contains("/") || value.contains("\\")) {
            try {
                return Path.of(value).toAbsolutePath().normalize().toString();
            } catch (Exception ignored) {
                return value;
            }
        }
        return value;
    }

    private static List<Path> defaultTesseractCandidates() {
        List<Path> paths = new ArrayList<>();
        paths.add(Path.of("C:\\Program Files\\Tesseract-OCR\\tesseract.exe"));
        String localApp = System.getenv("LOCALAPPDATA");
        if (localApp != null && !localApp.isBlank()) {
            paths.add(Path.of(localApp, "Programs", "Tesseract-OCR", "tesseract.exe"));
        }
        String prog86 = System.getenv("ProgramFiles(x86)");
        if (prog86 != null && !prog86.isBlank()) {
            paths.add(Path.of(prog86, "Tesseract-OCR", "tesseract.exe"));
        }
        return paths;
    }

    private static List<Path> defaultPopplerCandidates(String exeName) {
        List<Path> paths = new ArrayList<>();
        String localApp = System.getenv("LOCALAPPDATA");
        if (localApp != null && !localApp.isBlank()) {
            paths.add(Path.of(localApp, "Microsoft", "WinGet", "Links", exeName));
            Path pkgRoot = Path.of(localApp, "Microsoft", "WinGet", "Packages");
            if (Files.isDirectory(pkgRoot)) {
                try (Stream<Path> dirs = Files.list(pkgRoot)) {
                    dirs.filter(d -> d.getFileName().toString().toLowerCase().contains("poppler"))
                            .forEach(d -> {
                                try (Stream<Path> walk = Files.walk(d, 4)) {
                                    walk.filter(p -> p.getFileName().toString().equalsIgnoreCase(exeName))
                                            .findFirst()
                                            .ifPresent(paths::add);
                                } catch (IOException ignored) {}
                            });
                } catch (IOException ignored) {}
            }
        }
        paths.add(Path.of("C:\\Program Files\\poppler\\Library\\bin", exeName));
        paths.add(Path.of("C:\\poppler\\Library\\bin", exeName));
        return paths;
    }

    private static String sanitizeLanguages(String raw) {
        if (raw == null || raw.isBlank()) return "eng";
        String cleaned = raw.trim().replaceAll("[^a-zA-Z0-9_+]", "");
        return cleaned.isEmpty() ? "eng" : cleaned;
    }

    private static String truncate(String text) {
        return text.length() > MAX_EXTRACTED_CHARS ? text.substring(0, MAX_EXTRACTED_CHARS) : text;
    }

    private static String buildInstructions(boolean enabled, boolean tessOk, boolean pdfTextOk, boolean pdfPpmOk) {
        if (!enabled) {
            return "OCR is disabled via OCR_ENABLED=false. Set OCR_ENABLED=true in .env to enable local text extraction.";
        }
        if (tessOk && pdfTextOk && pdfPpmOk) {
            return "All local OCR dependencies are installed and ready (Tesseract + Poppler PDF pipeline).";
        }
        List<String> steps = new ArrayList<>();
        if (!tessOk) {
            steps.add("Install Tesseract OCR: winget install --exact --id UB-Mannheim.TesseractOCR (or set TESSERACT_PATH in .env)");
        }
        if (!pdfTextOk || !pdfPpmOk) {
            steps.add("Install Poppler for PDF text/OCR: winget install --exact --id oschwartz10612.Poppler (or set PDFTOTEXT_PATH and PDFTOPPM_PATH in .env)");
        }
        return String.join(". ", steps) + ".";
    }

    private static void deleteQuietly(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {}
        }
    }

    private static void deleteDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(TesseractOcrService::deleteQuietly);
        } catch (IOException ignored) {}
    }
}
