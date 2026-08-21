package com.madp.seed;

import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;

/**
 * PostgreSQL {@code COPY} 기반 대량 적재.
 *
 * <p><b>JPA {@code save()} 루프로 50만 건을 넣으면 수십 분이 걸린다.</b> COPY는 같은 양을
 * 수분 안에 끝낸다. 더미 데이터 생성이 느리면 성능 측정을 반복할 수 없고, 반복할 수 없으면
 * Before/After 비교가 성립하지 않는다.
 *
 * <p><b>청크로 나눠 넘긴다.</b> 50만 행 CSV를 한 문자열로 만들면 힙에 수백 MB가 올라간다.
 * 10만 행씩 끊으면 메모리는 일정하게 유지되고 속도 차이는 거의 없다.
 *
 * <p><b>CSV 이스케이프를 직접 하지 않는다.</b> 값에 쉼표·따옴표·개행이 들어가면 열이 밀린다.
 * {@link #csvField}가 RFC 4180 규칙으로 감싼다 — 품목명 같은 자유 문자열이 실제로 그렇다.
 */
public final class CopyBulkWriter {

    private static final Logger log = LoggerFactory.getLogger(CopyBulkWriter.class);

    /** 한 번에 넘길 행 수. 메모리와 왕복 횟수의 절충점이다. */
    private static final int CHUNK_SIZE = 100_000;

    private final DataSource dataSource;

    public CopyBulkWriter(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * @param table   스키마를 포함한 테이블명 (예: {@code master_db.item})
     * @param columns 컬럼 순서. CSV 필드 순서와 일치해야 한다
     * @param rows    적재할 행
     * @param toCsv   행 하나를 CSV 한 줄로. 개행은 붙이지 않는다
     * @return 적재된 행 수
     */
    public <T> long copyIn(String table, String columns, List<T> rows,
                           Function<T, String> toCsv) {

        if (rows.isEmpty()) {
            return 0;
        }
        long total = 0;
        try (Connection connection = dataSource.getConnection()) {
            CopyManager copyManager = connection.unwrap(PGConnection.class).getCopyAPI();
            String sql = "COPY %s (%s) FROM STDIN WITH (FORMAT csv)".formatted(table, columns);

            for (int start = 0; start < rows.size(); start += CHUNK_SIZE) {
                int end = Math.min(start + CHUNK_SIZE, rows.size());
                StringBuilder buffer = new StringBuilder(CHUNK_SIZE * 64);
                for (T row : rows.subList(start, end)) {
                    buffer.append(toCsv.apply(row)).append('\n');
                }
                total += copyManager.copyIn(sql, new StringReader(buffer.toString()));
            }
        } catch (SQLException | IOException e) {
            throw new IllegalStateException("COPY into " + table + " failed", e);
        }
        log.info("COPY {} rows into {}", total, table);
        return total;
    }

    /**
     * CSV 필드로 변환한다.
     *
     * <p>null은 <b>빈 필드</b>가 되고, PostgreSQL COPY CSV는 인용되지 않은 빈 필드를
     * NULL로 읽는다. 리드타임 미설정 품목이 이 경로를 탄다.
     */
    public static String csvField(Object value) {
        if (value == null) {
            return "";
        }
        String text = stringify(value);
        if (text.indexOf(',') < 0 && text.indexOf('"') < 0
                && text.indexOf('\n') < 0 && text.indexOf('\r') < 0) {
            return text;
        }
        return '"' + text.replace("\"", "\"\"") + '"';
    }

    private static String stringify(Object value) {
        if (value instanceof BigDecimal decimal) {
            // 지수 표기(1E+3)는 NUMERIC 파싱에서 문제를 일으킨다
            return decimal.toPlainString();
        }
        if (value instanceof LocalDate date) {
            return date.toString();
        }
        if (value instanceof Boolean flag) {
            return flag ? "true" : "false";
        }
        return String.valueOf(value);
    }

    /** 여러 값을 CSV 한 줄로 잇는다. */
    public static String csvLine(Object... values) {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                line.append(',');
            }
            line.append(csvField(values[i]));
        }
        return line.toString();
    }
}
