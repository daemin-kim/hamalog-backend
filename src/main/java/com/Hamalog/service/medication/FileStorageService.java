package com.Hamalog.service.medication;

import com.Hamalog.exception.file.FileSaveFailException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@Service
public class FileStorageService {

    private final String uploadDir;

    private static final Map<String, List<String>> ALLOWED_FILE_SIGNATURES = Map.of(
        "image/jpeg", Arrays.asList("FFD8FF", "FFD8FFE0", "FFD8FFE1", "FFD8FFE2", "FFD8FFE3", "FFD8FFE8"),
        "image/png", List.of("89504E47"),
        "image/gif", Arrays.asList("474946383761", "474946383961"),
        "image/webp", List.of("52494646")
    );

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
        ".jpg", ".jpeg", ".png", ".gif", ".webp"
    );

    private static final Set<String> ALLOWED_MIME_TYPES = Set.of(
        "image/jpeg", "image/jpg", "image/png", "image/gif", "image/webp"
    );

    private static final Set<String> MALICIOUS_SIGNATURES = Set.of(
        "4D5A",
        "504B0304",
        "526172211A",
        "377ABCAF271C",
        "D0CF11E0A1B11AE1"
    );

    private static final long MAX_FILE_SIZE = 5L * 1024 * 1024;

    public FileStorageService(@Value("${hamalog.upload.image-dir:/data/hamalog/images}") String uploadDir) {
        // 상대 경로를 그대로 두면 MultipartFile.transferTo() 가 서블릿 컨테이너 임시 폴더 기준으로 해석한다
        String absolute = Paths.get(uploadDir).toAbsolutePath().normalize().toString();
        this.uploadDir = absolute.endsWith(File.separator) ? absolute : absolute + File.separator;
        log.info("FileStorageService initialized with upload directory: {}", this.uploadDir);
    }

    public String save(MultipartFile file) {
        log.debug("Starting file upload process for file: {}", 
                 file != null ? file.getOriginalFilename() : "null");

        validateBasicFile(file);
        validateFileSize(file);
        String contentType = validateMimeType(file);
        String extension = validateFileExtension(file);
        validateFileSignature(file, contentType);
        scanForMaliciousContent(file);
        return saveSecureFile(file, extension);
    }

    private void validateBasicFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            log.warn("File upload attempt with null or empty file");
            throw new FileSaveFailException();
        }

        String originalFilename = file.getOriginalFilename();
        if (!StringUtils.hasText(originalFilename)) {
            log.warn("File upload attempt with invalid filename");
            throw new FileSaveFailException();
        }
    }

    private void validateFileSize(MultipartFile file) {
        if (file.getSize() > MAX_FILE_SIZE) {
            log.warn("File size {} exceeds maximum allowed size {}", file.getSize(), MAX_FILE_SIZE);
            throw new FileSaveFailException();
        }
    }

    private String validateMimeType(MultipartFile file) {
        String contentType = file.getContentType();
        if (!StringUtils.hasText(contentType)) {
            log.warn("File upload with missing content type");
            throw new FileSaveFailException();
        }

        contentType = contentType.toLowerCase();
        if (!ALLOWED_MIME_TYPES.contains(contentType)) {
            log.warn("File upload with disallowed MIME type: {}", contentType);
            throw new FileSaveFailException();
        }

        return contentType;
    }

    private String validateFileExtension(MultipartFile file) {
        String originalFilename = file.getOriginalFilename();
        if (!StringUtils.hasText(originalFilename)) {
            throw new FileSaveFailException();
        }

        String extension = "";
        int lastDotIndex = originalFilename.lastIndexOf('.');
        if (lastDotIndex != -1 && lastDotIndex < originalFilename.length() - 1) {
            extension = originalFilename.substring(lastDotIndex).toLowerCase();
        }

        if (!StringUtils.hasText(extension) || !ALLOWED_EXTENSIONS.contains(extension)) {
            log.warn("File upload with disallowed extension: {}", extension);
            throw new FileSaveFailException();
        }

        return extension;
    }

    private void validateFileSignature(MultipartFile file, String contentType) {
        try (InputStream inputStream = file.getInputStream()) {
            byte[] header = new byte[12];
            int bytesRead = inputStream.read(header);
            
            if (bytesRead < 4) {
                log.warn("File too small to validate signature");
                throw new FileSaveFailException();
            }

            String fileSignature = bytesToHex(header, Math.min(bytesRead, 8));
            
            List<String> allowedSignatures = ALLOWED_FILE_SIGNATURES.get(contentType);
            if (allowedSignatures != null) {
                boolean signatureValid = allowedSignatures.stream()
                    .anyMatch(signature -> fileSignature.startsWith(signature));
                
                if (!signatureValid) {
                    log.warn("File signature validation failed. Expected signatures for {}: {}, but got: {}", 
                            contentType, allowedSignatures, fileSignature);
                    throw new FileSaveFailException();
                }
            }

        } catch (IOException e) {
            log.error("Error reading file for signature validation", e);
            throw new FileSaveFailException();
        }
    }

    private void scanForMaliciousContent(MultipartFile file) {
        try (InputStream inputStream = file.getInputStream()) {
            byte[] header = new byte[16];
            int bytesRead = inputStream.read(header);
            
            if (bytesRead > 0) {
                String fileSignature = bytesToHex(header, bytesRead);
                
                for (String maliciousSignature : MALICIOUS_SIGNATURES) {
                    if (fileSignature.startsWith(maliciousSignature)) {
                        log.error("Malicious file signature detected: {}", maliciousSignature);
                        throw new FileSaveFailException();
                    }
                }
            }

        } catch (IOException e) {
            log.error("Error scanning file for malicious content", e);
            throw new FileSaveFailException();
        }
    }

    private String saveSecureFile(MultipartFile file, String extension) {
        String fileName = UUID.randomUUID() + extension;
        Path savePath = Paths.get(uploadDir);

        File directory = savePath.toFile();
        if (!directory.exists() && !directory.mkdirs()) {
            log.error("Failed to create upload directory: {}", uploadDir);
            throw new FileSaveFailException();
        }

        File dest = new File(directory, fileName);
        try {
            file.transferTo(dest);
            log.info("File saved successfully: {} (original: {})", fileName, file.getOriginalFilename());
        } catch (Exception e) {
            log.error("Failed to save file: {}", fileName, e);
            throw new FileSaveFailException();
        }

        return fileName;
    }

    private String bytesToHex(byte[] bytes, int length) {
        StringBuilder hexString = new StringBuilder();
        for (int i = 0; i < length; i++) {
            String hex = Integer.toHexString(0xFF & bytes[i]);
            if (hex.length() == 1) {
                hexString.append('0');
            }
            hexString.append(hex);
        }
        return hexString.toString().toUpperCase();
    }

    public FileUploadSecurityInfo getSecurityInfo() {
        return new FileUploadSecurityInfo(
            MAX_FILE_SIZE,
            new HashSet<>(ALLOWED_MIME_TYPES),
            new HashSet<>(ALLOWED_EXTENSIONS),
            uploadDir
        );
    }

    public record FileUploadSecurityInfo(
        long maxFileSize,
        Set<String> allowedMimeTypes,
        Set<String> allowedExtensions,
        String uploadDirectory
    ) {}

    /**
     * 저장된 파일 조회
     */
    public byte[] getFile(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            log.warn("Attempt to get file with null or blank filename");
            throw new FileSaveFailException();
        }

        // 경로 조작 방지
        if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            log.warn("Path traversal attempt detected: {}", fileName);
            throw new FileSaveFailException();
        }

        Path filePath = Paths.get(uploadDir, fileName);
        File file = filePath.toFile();

        if (!file.exists() || !file.isFile()) {
            log.warn("File not found: {}", fileName);
            throw new FileSaveFailException();
        }

        try {
            return java.nio.file.Files.readAllBytes(filePath);
        } catch (IOException e) {
            log.error("Failed to read file: {}", fileName, e);
            throw new FileSaveFailException();
        }
    }

    /**
     * 파일 존재 여부 확인
     */
    public boolean exists(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return false;
        }
        Path filePath = Paths.get(uploadDir, fileName);
        return filePath.toFile().exists();
    }

    /**
     * 파일 삭제
     */
    /**
     * 저장된 파일을 새 이름(UUID)으로 복사한다. '기존 약에서 가져오기'로 새 스케줄을 만들 때 사진을 옮기는 데 쓴다.
     * 원본과 독립적인 파일이라 한쪽을 지우거나 바꿔도 다른 쪽에 영향이 없다.
     *
     * @return 새 파일 이름
     * @throws FileSaveFailException 원본이 없거나 이름이 올바르지 않거나 복사에 실패했을 때
     */
    public String copy(String sourceFileName) {
        if (sourceFileName == null || sourceFileName.isBlank()
                || sourceFileName.contains("..") || sourceFileName.contains("/") || sourceFileName.contains("\\")) {
            log.warn("Invalid source file name for copy: {}", sourceFileName);
            throw new FileSaveFailException();
        }
        Path source = Paths.get(uploadDir, sourceFileName);
        if (!source.toFile().isFile()) {
            log.warn("Source file not found for copy: {}", sourceFileName);
            throw new FileSaveFailException();
        }
        int dot = sourceFileName.lastIndexOf('.');
        String extension = dot >= 0 ? sourceFileName.substring(dot) : "";
        String newFileName = UUID.randomUUID() + extension;
        try {
            java.nio.file.Files.copy(source, Paths.get(uploadDir, newFileName));
            log.info("File copied: {} -> {}", sourceFileName, newFileName);
            return newFileName;
        } catch (java.io.IOException e) {
            log.error("Failed to copy file: {}", sourceFileName, e);
            throw new FileSaveFailException();
        }
    }

    public boolean delete(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            log.warn("Attempt to delete file with null or blank filename");
            return false;
        }

        // 경로 조작 방지
        if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            log.warn("Path traversal attempt detected in delete: {}", fileName);
            return false;
        }

        Path filePath = Paths.get(uploadDir, fileName);
        File file = filePath.toFile();

        if (!file.exists()) {
            log.info("File does not exist, nothing to delete: {}", fileName);
            return true;
        }

        boolean deleted = file.delete();
        if (deleted) {
            log.info("File deleted successfully: {}", fileName);
        } else {
            log.warn("Failed to delete file: {}", fileName);
        }
        return deleted;
    }

    /**
     * 파일의 Content-Type 반환
     */
    public String getContentType(String fileName) {
        if (fileName == null) {
            return "application/octet-stream";
        }

        String extension = "";
        int lastDotIndex = fileName.lastIndexOf('.');
        if (lastDotIndex != -1 && lastDotIndex < fileName.length() - 1) {
            extension = fileName.substring(lastDotIndex).toLowerCase();
        }

        return switch (extension) {
            case ".jpg", ".jpeg" -> "image/jpeg";
            case ".png" -> "image/png";
            case ".gif" -> "image/gif";
            case ".webp" -> "image/webp";
            default -> "application/octet-stream";
        };
    }
}
