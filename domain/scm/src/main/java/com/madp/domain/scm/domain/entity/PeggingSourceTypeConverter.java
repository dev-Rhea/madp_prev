package com.madp.domain.scm.domain.entity;

import com.madp.domain.scm.domain.vo.PeggingSourceType;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * {@link PeggingSourceType} ↔ {@code mrp_pegging.source_type} 문자열.
 *
 * <p><b>도메인 이름과 저장 값이 다르다.</b> 도메인에서는 그래프 노드의 종류를 말하므로
 * DEMAND/ITEM이 읽기 좋고, 스키마에서는 "어느 테이블을 가리키는 참조인가"를 말하므로
 * PRODUCTION_PLAN/MRP가 맞다. 둘 중 하나를 상대에게 맞추는 대신 여기서 한 번 옮긴다.
 *
 * <p>{@code @Enumerated(STRING)}을 쓰면 도메인 이름이 그대로 컬럼에 들어가 ERD와 어긋난다.
 */
@Converter(autoApply = false)
public class PeggingSourceTypeConverter
        implements AttributeConverter<PeggingSourceType, String> {

    private static final String PRODUCTION_PLAN = "PRODUCTION_PLAN";
    private static final String MRP = "MRP";

    @Override
    public String convertToDatabaseColumn(PeggingSourceType attribute) {
        if (attribute == null) {
            return null;
        }
        return switch (attribute) {
            case DEMAND -> PRODUCTION_PLAN;
            case ITEM -> MRP;
        };
    }

    @Override
    public PeggingSourceType convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        return switch (dbData) {
            case PRODUCTION_PLAN -> PeggingSourceType.DEMAND;
            case MRP -> PeggingSourceType.ITEM;
            default -> throw new IllegalArgumentException("unknown source_type: " + dbData);
        };
    }
}
