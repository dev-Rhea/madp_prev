package com.madp.domain.master.domain.entity;

import com.madp.common.jpa.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 생산 캘린더 — 공장별 하루의 가동 여부.
 *
 * <p><b>이 테이블이 Lead Time Offsetting의 뿌리 데이터다.</b> 가동일 역산은 MRP 계산마다
 * 수십만 번 호출되므로, 여기를 매번 조회하면 배치가 끝나지 않는다. 실제 계산은
 * {@code BitSetWorkingCalendar}에 한 번 적재한 뒤 메모리에서 한다.
 *
 * <p><b>복합 PK</b>({@code plantId} + {@code calendarDate})다. 하루에 한 행이므로
 * 대리 키를 둘 이유가 없고, 복합 PK 자체가 중복 등록(ERR_PP_005)을 DB 수준에서 막는다.
 *
 * <p>{@code calendarDate}는 {@code LocalDate}다 — Plant 로컬 날짜이지 시각이 아니다.
 */
@Entity
@Table(name = "production_calendar", schema = "master_db")
public class ProductionCalendar extends BaseTimeEntity {

    @EmbeddedId
    private CalendarKey id;

    @Column(name = "is_working_day", nullable = false)
    private boolean workingDay;

    @Column(name = "shift", length = 20)
    private String shift;

    @Column(name = "day_type", length = 20)
    private String dayType;

    protected ProductionCalendar() {
    }

    private ProductionCalendar(CalendarKey id, boolean workingDay, String shift, String dayType) {
        this.id = id;
        this.workingDay = workingDay;
        this.shift = shift;
        this.dayType = dayType;
    }

    public static ProductionCalendar create(Long plantId, LocalDate date,
                                            boolean workingDay, String shift, String dayType) {
        MasterFields.requireId(plantId, "plantId");
        Objects.requireNonNull(date, "calendarDate must not be null");
        return new ProductionCalendar(new CalendarKey(plantId, date), workingDay, shift, dayType);
    }

    /** 재등록 시 덮어쓴다. 캘린더는 정정이 잦아 삭제 후 재삽입보다 갱신이 자연스럽다. */
    public void change(boolean workingDay, String shift, String dayType) {
        this.workingDay = workingDay;
        this.shift = shift;
        this.dayType = dayType;
    }

    public Long getPlantId() {
        return id.getPlantId();
    }

    public LocalDate getCalendarDate() {
        return id.getCalendarDate();
    }

    public boolean isWorkingDay() {
        return workingDay;
    }

    public String getShift() {
        return shift;
    }

    public String getDayType() {
        return dayType;
    }

    /** 복합 PK. */
    @Embeddable
    public static class CalendarKey implements Serializable {

        @Column(name = "plant_id", nullable = false)
        private Long plantId;

        @Column(name = "calendar_date", nullable = false)
        private LocalDate calendarDate;

        protected CalendarKey() {
        }

        public CalendarKey(Long plantId, LocalDate calendarDate) {
            this.plantId = plantId;
            this.calendarDate = calendarDate;
        }

        public Long getPlantId() {
            return plantId;
        }

        public LocalDate getCalendarDate() {
            return calendarDate;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof CalendarKey other)) {
                return false;
            }
            return Objects.equals(plantId, other.plantId)
                    && Objects.equals(calendarDate, other.calendarDate);
        }

        @Override
        public int hashCode() {
            return Objects.hash(plantId, calendarDate);
        }

        @Override
        public String toString() {
            return plantId + "@" + calendarDate;
        }
    }
}
