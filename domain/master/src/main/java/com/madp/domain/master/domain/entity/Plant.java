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

import java.time.DateTimeException;
import java.time.ZoneId;

/**
 * 공장.
 *
 * <p><b>timezone은 8월에 저장만 하고 계산에 쓰지 않는다.</b> 단일 Plant,
 * {@code Asia/Seoul} 고정으로 시작한다. 컬럼을 지금 잡아두면 다공장 전환 시
 * {@link #zoneId()}를 주입하는 지점만 바꾸면 된다.
 *
 * <p>다만 <b>값 자체는 등록 시점에 검증한다.</b> 나중에 파싱하다 터지면 원인을 찾기 어렵다.
 */
@Entity
@Table(name = "plant", schema = "master_db")
public class Plant extends BaseTimeEntity {

    public static final String DEFAULT_TIMEZONE = "Asia/Seoul";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "plant_id")
    private Long id;

    @Column(name = "plant_code", nullable = false, unique = true, length = 50)
    private String plantCode;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "timezone", nullable = false, length = 50)
    private String timezone;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    protected Plant() {
    }

    private Plant(String plantCode, String name, String timezone) {
        this.plantCode = plantCode;
        this.name = name;
        this.timezone = timezone;
    }

    /**
     * @param timezone null이거나 비어 있으면 {@link #DEFAULT_TIMEZONE}
     * @throws BusinessException 유효하지 않은 timezone
     */
    public static Plant create(String plantCode, String name, String timezone) {
        MasterFields.requireText(plantCode, "plantCode");
        MasterFields.requireText(name, "name");
        return new Plant(plantCode.trim(), name.trim(), validateTimezone(timezone));
    }

    public void update(String name, String timezone) {
        MasterFields.requireText(name, "name");
        this.name = name.trim();
        this.timezone = validateTimezone(timezone);
    }

    public void deactivate() {
        this.active = false;
    }

    public void activate() {
        this.active = true;
    }

    /** 계산에 쓸 ZoneId. 다공장 전환 시 이 메서드가 주입 지점이 된다. */
    public ZoneId zoneId() {
        return ZoneId.of(timezone);
    }

    private static String validateTimezone(String timezone) {
        if (timezone == null || timezone.isBlank()) {
            return DEFAULT_TIMEZONE;
        }
        String trimmed = timezone.trim();
        try {
            ZoneId.of(trimmed);
        } catch (DateTimeException e) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "invalid timezone: " + trimmed)
                    .onField("timezone");
        }
        return trimmed;
    }

    public Long getId() {
        return id;
    }

    public String getPlantCode() {
        return plantCode;
    }

    public String getName() {
        return name;
    }

    public String getTimezone() {
        return timezone;
    }

    public boolean isActive() {
        return active;
    }
}
