package com.Hamalog.service.medication;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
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
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * 약 사진 파일 저장소 (로컬 디스크, 운영은 Compose 볼륨)
 *
 * <p>오류 구분: 이미지가 아니거나 형식·확장자·파일 내용(매직 넘버)이 맞지 않음 → 400 INVALID_FILE_TYPE,
 * 5MB 초과 → 413 FILE_SIZE_EXCEEDED, 디스크 쓰기·읽기 실패 → 500 FILE_SAVE_FAIL(알림),
 * 저장된 파일이 없음 → 404 FILE_NOT_FOUND.
 */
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
            throw invalidFileType();
        }

        String originalFilename = file.getOriginalFilename();
        if (!StringUtils.hasText(originalFilename)) {
            log.warn("File upload attempt with invalid filename");
            throw invalidFileType();
        }
    }

    private void validateFileSize(MultipartFile file) {
        if (file.getSize() > MAX_FILE_SIZE) {
            log.warn("File size {} exceeds maximum allowed size {}", file.getSize(), MAX_FILE_SIZE);
            throw new CustomException(ErrorCode.FILE_SIZE_EXCEEDED);
        }
    }

    private String validateMimeType(MultipartFile file) {
        String contentType = file.getContentType();
        if (!StringUtils.hasText(contentType)) {
            log.warn("File upload with missing content type");
            throw invalidFileType();
        }

        contentType = contentType.toLowerCase();
        if (!ALLOWED_MIME_TYPES.contains(contentType)) {
            log.warn("File upload with disallowed MIME type: {}", contentType);
            throw invalidFileType();
        }

        return contentType;
    }

    private String validateFileExtension(MultipartFile file) {
        String originalFilename = file.getOriginalFilename();
        if (!StringUtils.hasText(originalFilename)) {
            throw invalidFileType();
        }

        String extension = "";
        int lastDotIndex = originalFilename.lastIndexOf('.');
        if (lastDotIndex != -1 && lastDotIndex < originalFilename.length() - 1) {
            extension = originalFilename.substring(lastDotIndex).toLowerCase();
        }

        if (!StringUtils.hasText(extension) || !ALLOWED_EXTENSIONS.contains(extension)) {
            log.warn("File upload with disallowed extension: {}", extension);
            throw invalidFileType();
        }

        return extension;
    }

    private void validateFileSignature(MultipartFile file, String contentType) {
        try (InputStream inputStream = file.getInputStream()) {
            byte[] header = new byte[12];
            int bytesRead = inputStream.read(header);
            
            if (bytesRead < 4) {
                log.warn("File too small to validate signature");
                throw invalidFileType();
            }

            String fileSignature = bytesToHex(header, Math.min(bytesRead, 8));
            
            List<String> allowedSignatures = ALLOWED_FILE_SIGNATURES.get(contentType);
            if (allowedSignatures != null) {
                boolean signatureValid = allowedSignatures.stream()
                    .anyMatch(signature -> fileSignature.startsWith(signature));
                
                if (!signatureValid) {
                    log.warn("File signature validation failed. Expected signatures for {}: {}, but got: {}", 
                            contentType, allowedSignatures, fileSignature);
                    throw invalidFileType();
                }
            }

        } catch (IOException e) {
            log.error("Error reading file for signature validation", e);
            throw new FileSaveFailException(e);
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
                        throw invalidFileType();
                    }
                }
            }

        } catch (IOException e) {
            log.error("Error scanning file for malicious content", e);
            throw new FileSaveFailException(e);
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
            throw new FileSaveFailException(e);
        }

        return fileName;
    }

    private static CustomException invalidFileType() {
        return new CustomException(ErrorCode.INVALID_FILE_TYPE);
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
            throw new CustomException(ErrorCode.FILE_NOT_FOUND);
        }

        // 경로 조작 방지
        if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            log.warn("Path traversal attempt detected: {}", fileName);
            throw new CustomException(ErrorCode.FILE_NOT_FOUND);
        }

        Path filePath = Paths.get(uploadDir, fileName);
        File file = filePath.toFile();

        if (!file.exists() || !file.isFile()) {
            log.warn("File not found: {}", fileName);
            throw new CustomException(ErrorCode.FILE_NOT_FOUND);
        }

        try {
            return java.nio.file.Files.readAllBytes(filePath);
        } catch (IOException e) {
            log.error("Failed to read file: {}", fileName, e);
            throw new CustomException(ErrorCode.INTERNAL_SERVER_ERROR, e);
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
     * @throws CustomException FILE_NOT_FOUND(원본이 없거나 이름이 올바르지 않음), FILE_SAVE_FAIL(복사 실패)
     */
    public String copy(String sourceFileName) {
        if (sourceFileName == null || sourceFileName.isBlank()
                || sourceFileName.contains("..") || sourceFileName.contains("/") || sourceFileName.contains("\\")) {
            log.warn("Invalid source file name for copy: {}", sourceFileName);
            throw new CustomException(ErrorCode.FILE_NOT_FOUND);
        }
        Path source = Paths.get(uploadDir, sourceFileName);
        if (!source.toFile().isFile()) {
            log.warn("Source file not found for copy: {}", sourceFileName);
            throw new CustomException(ErrorCode.FILE_NOT_FOUND);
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
            throw new FileSaveFailException(e);
        }
    }

    /**
     * DB 변경이 커밋된 뒤에 파일을 지운다 (스케줄 삭제·사진 교체·사진 삭제·회원 최종 삭제).
     *
     * <p>먼저 지우고 DB 변경이 롤백되면 DB 가 없는 파일을 가리키게 되므로, 트랜잭션 안이면 커밋 후로 미룬다.
     * 롤백되면 지우지 않는다. 트랜잭션 밖에서 부르면 바로 지운다. 지우기 실패는 로그만 남긴다 (고아 파일, 데이터는 정상).
     */
    public void deleteAfterCommit(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            delete(fileName);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    delete(fileName);
                } catch (RuntimeException e) {
                    log.warn("Failed to delete file after commit: {}", fileName, e);
                }
            }
        });
    }

    /**
     * 트랜잭션 안에서 새로 저장한 파일을, 그 트랜잭션이 커밋되지 않으면(롤백·커밋 실패) 지운다 (사진 교체).
     * DB 가 새 파일을 가리키지 못한 채 고아 파일이 남지 않게 한다. 커밋되면 그대로 둔다. 트랜잭션 밖에서는 아무것도 하지 않는다.
     */
    public void deleteUnlessCommitted(String fileName) {
        if (fileName == null || fileName.isBlank() || !TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    return;
                }
                try {
                    delete(fileName);
                } catch (RuntimeException e) {
                    log.warn("Failed to delete file after rollback: {}", fileName, e);
                }
            }
        });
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
