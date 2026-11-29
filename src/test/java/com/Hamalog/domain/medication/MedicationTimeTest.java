package com.Hamalog.domain.medication;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("MedicationTime 도메인 테스트")
class MedicationTimeTest {

    private static final LocalDateTime DELETED_AT = LocalDateTime.of(2026, 11, 29, 15, 0);

    @Nested
    @DisplayName("soft delete")
    class SoftDelete {

        @Test
        @DisplayName("삭제 전에는 어느 시점이든 삭제 상태가 아니다")
        void notDeleted() {
            MedicationTime time = new MedicationTime(null, LocalTime.of(8, 0));

            assertThat(time.isDeleted()).isFalse();
            assertThat(time.isDeletedAt(DELETED_AT.plusYears(1))).isFalse();
        }

        @Test
        @DisplayName("삭제 시각 이전 회차는 유지되고, 삭제 시각과 같거나 이후인 회차는 삭제 상태다")
        void deletedAtBoundary() {
            MedicationTime time = new MedicationTime(null, LocalTime.of(20, 0));

            time.delete(DELETED_AT);

            assertThat(time.isDeleted()).isTrue();
            assertThat(time.isDeletedAt(DELETED_AT.minusSeconds(1))).isFalse();
            assertThat(time.isDeletedAt(DELETED_AT)).isTrue();
            assertThat(time.isDeletedAt(DELETED_AT.plusHours(5))).isTrue();
        }

        @Test
        @DisplayName("다시 삭제해도 처음 삭제 시각을 유지한다")
        void deleteTwiceKeepsFirst() {
            MedicationTime time = new MedicationTime(null, LocalTime.of(20, 0));

            time.delete(DELETED_AT);
            time.delete(DELETED_AT.plusDays(3));

            assertThat(time.getDeletedAt()).isEqualTo(DELETED_AT);
        }
    }
}
