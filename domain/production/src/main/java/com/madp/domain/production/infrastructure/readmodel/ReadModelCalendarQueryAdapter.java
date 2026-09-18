package com.madp.domain.production.infrastructure.readmodel;

import com.madp.common.api.CalendarQueryPort;
import com.madp.common.api.calendar.BitSetWorkingCalendar;
import com.madp.common.api.calendar.WorkingCalendar;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Date;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@link CalendarQueryPort}의 Read-Model 구현. master의 {@code CalendarService.load}와 같은 답을 낸다.
 *
 * <ul>
 *   <li>등록일만 계산기에 넣는다. 미등록일은 미등록으로 남아 {@code WorkingDayCalculator}가
 *       ERR_PP_006으로 끊는다 — 평일을 가동일로 채우지 않는다</li>
 *   <li>잘못된 구간은 master와 같은 코드(ERR_PP_006)로 거부한다</li>
 * </ul>
 *
 * <p>캐시를 두지 않는다. master는 Redis에 구간을 캐싱하지만, 이쪽은 같은 스키마의 작은
 * 테이블을 인덱스로 읽는다. 한 회차에 한 번 읽는다.
 *
 * <p>빈이 아니다. {@code ProductionMasterDataConfig}가 설정에 따라 넘긴다. scm의 같은 이름 클래스와
 * 스키마만 다르다.
 */
public class ReadModelCalendarQueryAdapter implements CalendarQueryPort {

    private final JdbcTemplate jdbc;

    public ReadModelCalendarQueryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public WorkingCalendar load(long plantId, LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new BusinessException(ErrorCode.ERR_PP_006, "from and to are required");
        }
        if (from.isAfter(to)) {
            throw new BusinessException(ErrorCode.ERR_PP_006)
                    .with("from", from.toString())
                    .with("to", to.toString());
        }

        Map<LocalDate, Boolean> registrations = new LinkedHashMap<>();
        jdbc.query("""
                        SELECT calendar_date, is_working_day FROM production_db.rm_calendar_day
                        WHERE plant_id = ? AND calendar_date BETWEEN ? AND ?
                        ORDER BY calendar_date
                        """,
                rs -> {
                    registrations.put(rs.getDate(1).toLocalDate(), rs.getBoolean(2));
                },
                plantId, Date.valueOf(from), Date.valueOf(to));
        return BitSetWorkingCalendar.ofRegistrations(from, to, registrations);
    }
}
