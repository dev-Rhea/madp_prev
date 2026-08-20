package com.madp.domain.scm.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Low-Level Code — 품목이 BOM 트리에서 등장하는 가장 깊은 레벨.
 *
 * <p><b>MRP 정확도의 뿌리다.</b> 동일 자재가 여러 레벨에 나오면, 얕은 레벨에서 소요량을
 * 확정해버리는 순간 깊은 레벨의 소요를 놓친다. LLC는 "이 자재를 언제까지 기다렸다가
 * 계산할 것인가"를 알려준다.
 *
 * <p><b>{@code isDirty}는 "무언가 바뀌었다"는 신호일 뿐 범위가 아니다.</b> LLC는 그래프
 * 전체를 보고 정해지므로 간선 하나가 바뀌면 어디의 레벨이든 흔들릴 수 있다. 그래서
 * 한 행이라도 dirty면 전량 재계산한다.
 *
 * <p>{@code item_id}가 곧 PK다. 품목당 한 행이므로 대리 키를 둘 이유가 없고,
 * MRP가 품목 ID로 직접 찾는 경로가 가장 빈번하다.
 */
@Entity
@Table(
        name = "item_llc",
        schema = "scm_db",
        indexes = {
                @Index(name = "idx_llc_level", columnList = "low_level_code"),
                @Index(name = "idx_llc_dirty", columnList = "is_dirty")
        })
public class ItemLlc {

    @Id
    @Column(name = "item_id")
    private Long itemId;

    @Column(name = "low_level_code", nullable = false)
    private int lowLevelCode;

    @Column(name = "is_dirty", nullable = false)
    private boolean dirty;

    @Column(name = "calculated_at")
    private Instant calculatedAt;

    protected ItemLlc() {
    }

    private ItemLlc(Long itemId, int lowLevelCode, boolean dirty, Instant calculatedAt) {
        this.itemId = itemId;
        this.lowLevelCode = lowLevelCode;
        this.dirty = dirty;
        this.calculatedAt = calculatedAt;
    }

    /** 계산 결과로 생성. */
    public static ItemLlc calculated(Long itemId, int lowLevelCode, Instant calculatedAt) {
        if (itemId == null) {
            throw new IllegalArgumentException("itemId must not be null");
        }
        if (lowLevelCode < 0) {
            throw new IllegalArgumentException("lowLevelCode must not be negative: " + lowLevelCode);
        }
        return new ItemLlc(itemId, lowLevelCode, false, calculatedAt);
    }

    /** 재계산 결과 반영. dirty를 내린다. */
    public void refresh(int lowLevelCode, Instant calculatedAt) {
        if (lowLevelCode < 0) {
            throw new IllegalArgumentException("lowLevelCode must not be negative: " + lowLevelCode);
        }
        this.lowLevelCode = lowLevelCode;
        this.dirty = false;
        this.calculatedAt = calculatedAt;
    }

    /** BOM이 바뀌었음을 표시. 계산은 하지 않는다. */
    public void markDirty() {
        this.dirty = true;
    }

    public Long getItemId() {
        return itemId;
    }

    public int getLowLevelCode() {
        return lowLevelCode;
    }

    public boolean isDirty() {
        return dirty;
    }

    public Instant getCalculatedAt() {
        return calculatedAt;
    }
}
