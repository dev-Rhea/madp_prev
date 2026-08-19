package com.madp.common.jpa;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;

/**
 * {@link YearMonth} ↔ {@code VARCHAR(7)} 변환.
 *
 * <p><b>왜 문자열인가</b> — ERD가 {@code year_month VARCHAR(7)}로 정의한다. DATE로 두면
 * "9월"을 표현하려고 임의의 일(1일)을 넣게 되고, 그 값이 계획 날짜인 것처럼 오해된다.
 * {@code 2026-09}는 월 자체가 의미이지 특정 날짜가 아니다.
 *
 * <p><b>자바 쪽은 문자열이 아니라 {@link YearMonth}로 다룬다.</b> 문자열로 들고 다니면
 * 형식 검증이 여기저기 흩어지고 월 비교가 사전순 비교가 된다.
 *
 * <p>{@code autoApply = false} — 적용 대상을 필드에서 명시한다. 전역 적용은 의도치 않은
 * 컬럼까지 잡는다.
 */
@Converter(autoApply = false)
public class YearMonthConverter implements AttributeConverter<YearMonth, String> {

    @Override
    public String convertToDatabaseColumn(YearMonth attribute) {
        return attribute == null ? null : attribute.toString();
    }

    @Override
    public YearMonth convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isBlank()) {
            return null;
        }
        try {
            return YearMonth.parse(dbData.trim());
        } catch (DateTimeParseException e) {
            // 저장된 값이 깨졌다는 뜻이다. 조용히 null로 만들면 계획이 사라진 것처럼 보인다
            throw new IllegalStateException("invalid year_month in database: " + dbData, e);
        }
    }
}
