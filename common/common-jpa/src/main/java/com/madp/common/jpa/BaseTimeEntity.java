package com.madp.common.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;

/**
 * 생성·수정 감사 컬럼. 모든 엔티티가 상속한다.
 *
 * <p><b>{@link Instant}를 쓴다.</b> 감사 시각은 "언제 일어났는가"이므로 UTC 시각이 맞다.
 * 계획 날짜({@code plan_date}, {@code require_date})와는 성격이 다르다 — 그쪽은
 * Plant 로컬 <em>날짜</em>이므로 {@code LocalDate}이고 절대 시각으로 바꾸지 않는다.
 * 이 둘을 섞으면 하루 밀림이 생긴다.
 *
 * <p>{@code updatable = false}로 생성 정보가 수정 시 덮이지 않게 막는다.
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class BaseTimeEntity {

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @CreatedBy
    @Column(name = "created_by", length = 50, updatable = false)
    private String createdBy;

    @LastModifiedBy
    @Column(name = "updated_by", length = 50)
    private String updatedBy;

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }
}
