package com.Hamalog.domain.report;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 리포트 문장용 표기 (ux writing.md §6 숫자·날짜·시간 표기)
 *
 * - 길이: "N시간 M분", 0분은 생략 (7시간 50분, 8시간, 45분)
 * - 시각: "오전/오후 h:mm", 0시 = 오전 12:00, 12시 = 오후 12:00
 * - 날짜: "M월 D일", 기준 날짜와 연도가 다르면 "YYYY년 M월 D일"
 * - 점수: 소수 첫째 자리, .0 은 생략 (5.5, 6)
 */
public final class ReportText {

    private ReportText() {
    }

    public static String duration(int minutes) {
        int hours = minutes / 60;
        int rest = minutes % 60;
        if (hours == 0) {
            return rest + "분";
        }
        return rest == 0 ? hours + "시간" : hours + "시간 " + rest + "분";
    }

    public static String clockTime(LocalTime time) {
        int hour = time.getHour();
        String meridiem = hour < 12 ? "오전" : "오후";
        int displayHour = hour % 12 == 0 ? 12 : hour % 12;
        return String.format("%s %d:%02d", meridiem, displayHour, time.getMinute());
    }

    /**
     * 문장 안의 시각 표기: 0시대 '밤 12시 10분', 1~4시 '새벽 2시 30분', 그 외 '오전 7시'·'오후 11시 20분'.
     * 0분이면 '시'까지만 쓴다. (화면 표기 'clockTime' 과 다름)
     */
    public static String sentenceTime(LocalTime time) {
        int hour = time.getHour();
        String period;
        int displayHour;
        if (hour == 0) {
            period = "밤";
            displayHour = 12;
        } else if (hour <= 4) {
            period = "새벽";
            displayHour = hour;
        } else if (hour < 12) {
            period = "오전";
            displayHour = hour;
        } else {
            period = "오후";
            displayHour = hour == 12 ? 12 : hour - 12;
        }
        String text = period + " " + displayHour + "시";
        return time.getMinute() == 0 ? text : text + " " + time.getMinute() + "분";
    }

    public static String date(LocalDate date, LocalDate reference) {
        String monthDay = date.getMonthValue() + "월 " + date.getDayOfMonth() + "일";
        return date.getYear() == reference.getYear() ? monthDay : date.getYear() + "년 " + monthDay;
    }

    public static String score(double score) {
        double rounded = Math.round(score * 10) / 10.0;
        if (rounded == Math.rint(rounded)) {
            return String.valueOf((long) rounded);
        }
        return String.valueOf(rounded);
    }
}
