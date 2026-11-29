package com.Hamalog.exception.medication;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;

/**
 * 같은 복용 회차(복약 시간 + 날짜)에 기록이 이미 있을 때 발생
 */
public class DuplicateMedicationRecordException extends CustomException {

    public DuplicateMedicationRecordException() {
        super(ErrorCode.DUPLICATE_MEDICATION_RECORD);
    }
}
