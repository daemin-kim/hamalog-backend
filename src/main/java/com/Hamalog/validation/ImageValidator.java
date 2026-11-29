package com.Hamalog.validation;

import com.Hamalog.exception.ErrorCode;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.multipart.MultipartFile;

/**
 * 업로드 이미지 검증 ({@link ValidImage})
 *
 * <p>위반 시 GlobalExceptionHandler 가 {@link #errorCodeFor} 로 파일 오류 코드를 고른다:
 * 크기 초과 413 FILE_SIZE_EXCEEDED, 파일 이름·형식·파일 내용(매직 넘버) 오류 400 INVALID_FILE_TYPE.
 */
@Slf4j
public class ImageValidator implements ConstraintValidator<ValidImage, MultipartFile> {

    /**
     * 위반한 파일의 오류 코드: 크기가 한도를 넘으면 FILE_SIZE_EXCEEDED, 그 밖(이름·형식·내용)은 INVALID_FILE_TYPE
     */
    public static ErrorCode errorCodeFor(MultipartFile file, ValidImage annotation) {
        return file != null && file.getSize() > annotation.maxSize()
                ? ErrorCode.FILE_SIZE_EXCEEDED
                : ErrorCode.INVALID_FILE_TYPE;
    }

    private long maxSize;
    private List<String> allowedContentTypes;

    @Override
    public void initialize(ValidImage annotation) {
        this.maxSize = annotation.maxSize();
        this.allowedContentTypes = Arrays.asList(annotation.allowedContentTypes());
    }

    @Override
    public boolean isValid(MultipartFile file, ConstraintValidatorContext context) {
        // null 또는 빈 파일은 유효함 (선택사항)
        if (file == null || file.isEmpty()) {
            return true;
        }

        // ✅ 파일명 검증 (Path Traversal 공격 방지)
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || !isValidFilename(originalFilename)) {
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(
                "Invalid filename. Only alphanumeric characters, dash, underscore, and dot are allowed"
            ).addConstraintViolation();

            log.warn("[UPLOAD] Invalid filename detected - possible path traversal attack: {}", originalFilename);
            return false;
        }

        // ✅ 파일 크기 검증
        if (file.getSize() > maxSize) {
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(
                String.format("File size exceeds maximum allowed size of %d MB", maxSize / (1024 * 1024))
            ).addConstraintViolation();

            log.warn("[UPLOAD] File size exceeds limit - size: {} bytes, max: {} bytes",
                file.getSize(), maxSize);
            return false;
        }

        // ✅ 파일 타입 검증
        String contentType = file.getContentType();
        if (contentType == null || !allowedContentTypes.contains(contentType)) {
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(
                String.format("Invalid file type. Allowed types: %s", String.join(", ", allowedContentTypes))
            ).addConstraintViolation();

            log.warn("[UPLOAD] Invalid content type - type: {}", contentType);
            return false;
        }

        // ✅ 파일 헤더 검증 (Magic Number)
        try {
            if (!isValidImageHeader(file)) {
                context.disableDefaultConstraintViolation();
                context.buildConstraintViolationWithTemplate(
                    "File header does not match its content type"
                ).addConstraintViolation();

                log.warn("[UPLOAD] Invalid file header - possible malicious file");
                return false;
            }
        } catch (IOException e) {
            log.error("[UPLOAD] Error reading file header", e);
            return false;
        }

        return true;
    }

    /**
     * 파일명 유효성 검증 (Path Traversal 공격 방지)
     * 알파벳, 숫자, 하이픈, 언더스코어, 점만 허용
     */
    private boolean isValidFilename(String filename) {
        if (filename == null || filename.trim().isEmpty()) {
            return false;
        }

        // 경로 순회 시도 차단
        if (filename.contains("..") || filename.contains("/") || filename.contains("\\")) {
            return false;
        }

        // 안전한 문자만 허용 (알파벳, 숫자, -, _, .)
        return filename.matches("^[a-zA-Z0-9._-]+$");
    }

    /**
     * 파일 헤더(Magic Number)로 실제 파일 타입 검증
     */
    private boolean isValidImageHeader(MultipartFile file) throws IOException {
        byte[] header = new byte[8];
        if (file.getInputStream().read(header) != 8) {
            return false;
        }

        // JPEG: FF D8 FF
        if (header[0] == (byte) 0xFF && header[1] == (byte) 0xD8 && header[2] == (byte) 0xFF) {
            return "image/jpeg".equals(file.getContentType());
        }

        // PNG: 89 50 4E 47
        if (header[0] == (byte) 0x89 && header[1] == 0x50 &&
            header[2] == 0x4E && header[3] == 0x47) {
            return "image/png".equals(file.getContentType());
        }

        // GIF: 47 49 46
        if (header[0] == 0x47 && header[1] == 0x49 && header[2] == 0x46) {
            return "image/gif".equals(file.getContentType());
        }

        // WebP: 52 49 46 46 ... 57 45 42 50
        if (header[0] == 0x52 && header[1] == 0x49 &&
            header[2] == 0x46 && header[3] == 0x46) {
            return "image/webp".equals(file.getContentType());
        }

        return false;
    }
}
