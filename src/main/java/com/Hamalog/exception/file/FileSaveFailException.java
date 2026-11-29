package com.Hamalog.exception.file;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;

/**
 * 디스크에 파일을 쓰거나 읽지 못함 (서버 문제, 500). 잘못된 파일은 INVALID_FILE_TYPE·FILE_SIZE_EXCEEDED 를 쓴다.
 */
public class FileSaveFailException extends CustomException {
    public FileSaveFailException() {
        super(ErrorCode.FILE_SAVE_FAIL);
    }

    public FileSaveFailException(Throwable cause) {
        super(ErrorCode.FILE_SAVE_FAIL, cause);
    }
}
