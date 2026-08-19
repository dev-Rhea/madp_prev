package com.madp.domain.master.domain.entity;

import com.madp.common.jpa.BaseTimeEntity;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * 생산 라인.
 *
 * <p><b>dailyCapacity가 월→일 분배의 CAPA 판정 기준</b>이다. 분배 결과가 이 값을 넘으면
 * 8월에는 ERR_PP_014 경고만 붙이고 등록을 허용한다 (INFINITE 모드). 자동 평준화는 하지 않는다.
 *
 * <p><b>setupGroup은 생산순서의 셋업 그룹핑 키</b>다. 같은 그룹끼리 인접 배치해
 * 도장 색교체 같은 전환 비용을 줄인다.
 */
@Entity
@Table(name = "line", schema = "master_db")
public class Line extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "line_id")
    private Long id;

    @Column(name = "plant_id", nullable = false)
    private Long plantId;

    @Column(name = "line_code", nullable = false, unique = true, length = 50)
    private String lineCode;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "daily_capacity", precision = 15, scale = 3)
    private BigDecimal dailyCapacity;

    @Column(name = "setup_group", length = 50)
    private String setupGroup;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    protected Line() {
    }

    private Line(Long plantId, String lineCode, String name,
                 BigDecimal dailyCapacity, String setupGroup) {
        this.plantId = plantId;
        this.lineCode = lineCode;
        this.name = name;
        this.dailyCapacity = dailyCapacity;
        this.setupGroup = setupGroup;
    }

    /**
     * @throws BusinessException 일일 생산능력이 0 이하 (ERR_PP_004)
     */
    public static Line create(Long plantId, String lineCode, String name,
                              BigDecimal dailyCapacity, String setupGroup) {
        MasterFields.requireId(plantId, "plantId");
        MasterFields.requireText(lineCode, "lineCode");
        MasterFields.requireText(name, "name");
        validateCapacity(dailyCapacity);
        return new Line(plantId, lineCode.trim(), name.trim(), dailyCapacity, setupGroup);
    }

    public void update(String name, BigDecimal dailyCapacity, String setupGroup) {
        MasterFields.requireText(name, "name");
        validateCapacity(dailyCapacity);
        this.name = name.trim();
        this.dailyCapacity = dailyCapacity;
        this.setupGroup = setupGroup;
    }

    public void deactivate() {
        this.active = false;
    }

    public void activate() {
        this.active = true;
    }

    /** CAPA가 설정되어 있는지. 없으면 무한 능력으로 본다. */
    public boolean hasCapacity() {
        return dailyCapacity != null && dailyCapacity.signum() > 0;
    }

    /** 일일 생산능력을 초과하는지. 8월에는 경고 판정에만 쓴다. */
    public boolean exceedsCapacity(BigDecimal plannedQty) {
        return hasCapacity() && plannedQty != null && plannedQty.compareTo(dailyCapacity) > 0;
    }

    private static void validateCapacity(BigDecimal dailyCapacity) {
        if (dailyCapacity != null && dailyCapacity.signum() <= 0) {
            throw new BusinessException(ErrorCode.ERR_PP_004)
                    .onField("dailyCapacity")
                    .with("dailyCapacity", dailyCapacity.toPlainString());
        }
    }

    public Long getId() {
        return id;
    }

    public Long getPlantId() {
        return plantId;
    }

    public String getLineCode() {
        return lineCode;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getDailyCapacity() {
        return dailyCapacity;
    }

    public String getSetupGroup() {
        return setupGroup;
    }

    public boolean isActive() {
        return active;
    }
}
