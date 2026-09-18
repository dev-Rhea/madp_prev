package com.madp.remote.master;

import com.madp.common.api.CalendarQueryPort;
import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.LineQueryPort;
import com.madp.common.api.MasterSnapshotPort;
import com.madp.common.api.calendar.BitSetWorkingCalendar;
import com.madp.common.api.calendar.WorkingCalendar;
import com.madp.common.api.dto.ItemInfo;
import com.madp.common.api.dto.LineInfo;
import com.madp.common.api.dto.SnapshotDigest;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * master 서비스의 {@code /internal/master/**}를 부르는 포트 구현들.
 *
 * <p>포트마다 클래스를 따로 둔다. 한 클래스가 여러 포트를 구현하면 그 빈이 모든 포트
 * 타입의 후보가 되어 주입이 모호해진다.
 *
 * <p>master 안의 구현과 <b>같은 계약</b>을 지킨다.
 * <ul>
 *   <li>없으면 {@link Optional#empty()} — 404를 예외로 올리지 않는다</li>
 *   <li>캘린더 구간이 잘못되면 master와 같은 ERR_PP_006. 보내기 전에 여기서 거른다 —
 *       원격 오류 응답을 해석해 같은 예외로 되살리는 것보다 확실하다</li>
 *   <li>캘린더는 등록 내역을 받아 master와 같은 팩토리로 조립한다. 미등록일은 미등록이다</li>
 * </ul>
 *
 * <p>그 밖의 실패(연결 거부, 5xx, 타임아웃)는 그대로 올라간다. master가 없으면 이 포트를
 * 쓰는 요청은 실패한다 — HTTP로 묶는 선택의 비용이다.
 */
public final class RemoteMasterAdapters {

    private RemoteMasterAdapters() {
    }

    static <T> Optional<T> getOptional(RestClient client, String uri, Class<T> type,
                                       Object... variables) {
        try {
            return Optional.ofNullable(client.get().uri(uri, variables).retrieve().body(type));
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.NOT_FOUND) {
                return Optional.empty();
            }
            throw e;
        }
    }

    public static final class Items implements ItemQueryPort {

        private static final ParameterizedTypeReference<List<ItemInfo>> LIST =
                new ParameterizedTypeReference<>() {
                };

        private final RestClient client;

        public Items(RestClient client) {
            this.client = client;
        }

        @Override
        public Optional<ItemInfo> findById(long itemId) {
            return getOptional(client, "/internal/master/items/{id}", ItemInfo.class, itemId);
        }

        @Override
        public List<ItemInfo> findAllByIds(List<Long> itemIds) {
            if (itemIds == null || itemIds.isEmpty()) {
                return List.of();
            }
            List<ItemInfo> found = client.post().uri("/internal/master/items/lookup")
                    .body(itemIds).retrieve().body(LIST);
            return found == null ? List.of() : found;
        }

        @Override
        public boolean exists(long itemId) {
            return findById(itemId).isPresent();
        }
    }

    public static final class Lines implements LineQueryPort {

        private static final ParameterizedTypeReference<List<LineInfo>> LIST =
                new ParameterizedTypeReference<>() {
                };

        private final RestClient client;

        public Lines(RestClient client) {
            this.client = client;
        }

        @Override
        public Optional<LineInfo> findById(long lineId) {
            return getOptional(client, "/internal/master/lines/{id}", LineInfo.class, lineId);
        }

        @Override
        public List<LineInfo> findActiveByPlant(long plantId) {
            List<LineInfo> lines = client.get()
                    .uri("/internal/master/lines?plantId={p}", plantId)
                    .retrieve().body(LIST);
            return lines == null ? List.of() : lines;
        }
    }

    public static final class Calendars implements CalendarQueryPort {

        private static final ParameterizedTypeReference<Map<LocalDate, Boolean>> REGISTRATIONS =
                new ParameterizedTypeReference<>() {
                };

        private final RestClient client;

        public Calendars(RestClient client) {
            this.client = client;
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
            Map<LocalDate, Boolean> registrations = client.get()
                    .uri("/internal/master/calendar?plantId={p}&from={f}&to={t}", plantId, from, to)
                    .retrieve().body(REGISTRATIONS);
            return BitSetWorkingCalendar.ofRegistrations(from, to,
                    registrations == null ? Map.of() : registrations);
        }
    }

    public static final class Snapshots implements MasterSnapshotPort {

        private static final ParameterizedTypeReference<List<SnapshotDigest>> DIGESTS =
                new ParameterizedTypeReference<>() {
                };

        private final RestClient client;

        public Snapshots(RestClient client) {
            this.client = client;
        }

        @Override
        public ReplayResult replayAll() {
            return client.post().uri("/internal/master/snapshots/replay")
                    .retrieve().body(ReplayResult.class);
        }

        @Override
        public List<SnapshotDigest> digest() {
            List<SnapshotDigest> digests = client.get().uri("/internal/master/snapshots/digest")
                    .retrieve().body(DIGESTS);
            return digests == null ? List.of() : digests;
        }
    }
}
