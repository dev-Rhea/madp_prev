package com.madp.readmodel;

import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.demand.api.DemandReadModelController;
import com.madp.domain.demand.infrastructure.readmodel.ReadModelItemQueryAdapter;
import com.madp.domain.master.api.dto.ItemCreateRequest;
import com.madp.domain.master.application.ItemService;
import com.madp.domain.master.domain.entity.ItemType;
import com.madp.support.IntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * demand Read-Model — demand가 master에 묻는 유일한 것(품목 존재)을 자기 테이블에서 답한다.
 */
@DisplayName("demand Read-Model — 품목 스냅샷")
class DemandReadModelIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private ItemService itemService;

    @Autowired
    private ItemQueryPort masterItems;

    @Autowired
    private DemandReadModelController demandReadModel;

    @Autowired
    private JdbcTemplate jdbc;

    private ReadModelItemQueryAdapter readModelItems;

    @BeforeEach
    void setUp() {
        readModelItems = new ReadModelItemQueryAdapter(jdbc);
        clean();
    }

    @AfterEach
    void clean() {
        jdbc.execute("DELETE FROM master_db.item WHERE item_code LIKE 'IT-DRM-%'");
        jdbc.execute("TRUNCATE master_db.outbox_event, demand_db.processed_event, "
                + "demand_db.rm_item");
    }

    private long createItem(String code) {
        return itemService.create(new ItemCreateRequest(code, code, ItemType.FERT, "EA", 1L, 3,
                LotSizingPolicy.L4L, null, null, null, null, BigDecimal.ZERO, null, null))
                .itemId();
    }

    @Test
    @DisplayName("★ 품목 등록·삭제가 이벤트로 흘러가 존재 확인이 master와 같은 답을 낸다")
    void existenceMatchesMaster() {
        long itemId = createItem("IT-DRM-A");

        assertThat(readModelItems.exists(itemId)).isTrue();
        assertThat(readModelItems.findById(itemId)).isEqualTo(masterItems.findById(itemId));

        itemService.delete(itemId);

        assertThat(readModelItems.exists(itemId))
                .as("삭제도 스냅샷으로 온다 — master와 같이 없는 것으로 본다")
                .isEqualTo(masterItems.exists(itemId))
                .isFalse();
    }

    @Test
    @DisplayName("대조와 재동기화가 동작한다")
    void reconcileAndResync() {
        createItem("IT-DRM-A");
        demandReadModel.resync(false);
        assertThat(demandReadModel.reconcile().data()).containsEntry("inSync", true);

        jdbc.execute("DELETE FROM demand_db.rm_item WHERE item_code = 'IT-DRM-A'");
        assertThat(demandReadModel.reconcile().data()).containsEntry("inSync", false);

        demandReadModel.resync(false);
        assertThat(demandReadModel.reconcile().data()).containsEntry("inSync", true);
    }
}
