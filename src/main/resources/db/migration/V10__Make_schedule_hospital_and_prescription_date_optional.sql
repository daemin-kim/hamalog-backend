-- 병원명·처방일을 선택값으로 (영양제·자가 복용 약은 병원/처방 정보가 없음)
ALTER TABLE medication_schedule
    MODIFY COLUMN hospital_name VARCHAR(20) NULL,
    MODIFY COLUMN prescription_date DATE NULL;
