package com.madp.common.event;

import java.time.Instant;

/**
 * 도메인 이벤트 공통 계약.
 *
 * <p><b>Spring의 {@code ApplicationEvent}를 상속하지 않는다.</b> Spring 4.2부터 임의 객체를
 * 발행할 수 있고, 상속하지 않으면 이 모듈의 의존이 <b>0</b>이 된다. 9월에 Kafka
 * {@code contract-*} 모듈로 옮길 때 payload 정의를 그대로 들고 가면 된다 —
 * 프레임워크 타입이 섞여 있으면 그때 벗겨내야 한다.
 *
 * <p><b>{@code aggregateVersion}을 지금부터 싣는다.</b> 8월 모놀리식에서는 쓰이지 않지만,
 * 9월에 Kafka 소비자가 stale 이벤트를 판정하는 기준이 된다. 나중에 추가하면 전량
 * 재동기화가 필요하다.
 */
public interface DomainEvent {

    /** 이벤트 종류. Kafka 토픽·라우팅 키의 기반이 된다. */
    String eventType();

    /**
     * 애그리거트 종류. 아웃박스의 {@code aggregate_type}이 된다.
     *
     * <p>{@code aggregateId}만으로는 무엇의 ID인지 알 수 없다 — 품목 1001과 수요계획 1001이
     * 같은 숫자다. 소비자가 Read-Model 테이블을 고르는 기준이다.
     */
    String aggregateType();

    /** 이벤트를 만들어낸 애그리거트의 ID. */
    Long aggregateId();

    /**
     * 애그리거트 버전 (낙관적 락 값).
     *
     * <p>9월 소비자가 {@code current >= incoming}이면 무시하는 데 쓴다.
     */
    Long aggregateVersion();

    /** 발생 시각 (UTC). 감사 시각이므로 {@link Instant}다. */
    Instant occurredAt();
}
