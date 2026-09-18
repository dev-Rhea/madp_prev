package com.madp.common.api.dto;

import java.util.Objects;

/**
 * 한 종류의 데이터 요약 — 발행 측과 Read-Model 측이 같은 식으로 계산해 비교한다.
 *
 * <p>건수만 비교하면 값이 어긋난 것을 못 잡는다. 행을 정렬해 이어 붙인 문자열의 MD5를
 * 함께 싣는다. 식은 양쪽 SQL이 정확히 같아야 하므로 각 구현이 주석으로 식을 밝힌다.
 *
 * @param kind     {@code item} · {@code bom} · {@code calendar} · {@code production_plan}
 * @param checksum 정렬된 행 표현의 MD5 (16진수)
 */
public record SnapshotDigest(String kind, long count, String checksum) {

    public SnapshotDigest {
        Objects.requireNonNull(kind, "kind must not be null");
    }
}
