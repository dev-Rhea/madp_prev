package com.madp.domain.master.domain.repository;

import com.madp.domain.master.domain.entity.Line;
import com.madp.domain.master.domain.entity.Plant;
import com.madp.domain.master.domain.entity.SalesChannel;
import com.madp.domain.master.domain.entity.Variant;
import com.madp.domain.master.domain.entity.Warehouse;

import java.util.List;
import java.util.Optional;

/**
 * 단순 마스터 5종의 저장소 계약.
 *
 * <p><b>왜 한 파일에 모았는가</b> — Plant·Line·Variant·Warehouse·SalesChannel은 도메인
 * 서비스가 없는 순수 CRUD다. 각각 파일을 나누면 다섯 개의 거의 동일한 인터페이스가 생기고,
 * 읽는 사람은 다섯 번 같은 것을 확인해야 한다. 계약을 한 눈에 보이게 두는 편이 낫다.
 *
 * <p>Item·Bom은 도메인 서비스(순환검증·전개)가 붙어 있어 별도 파일로 유지한다.
 *
 * <p>9월 서비스 분리 시 이 파일은 그대로 이동한다. 구현만 갈아끼운다.
 */
public final class MasterRepositories {

    private MasterRepositories() {
    }

    public interface Plants {
        Plant save(Plant plant);

        Optional<Plant> findById(Long id);

        boolean existsByPlantCode(String plantCode);

        /** @param active null이면 전체 */
        List<Plant> findAll(Boolean active);
    }

    public interface Lines {
        Line save(Line line);

        Optional<Line> findById(Long id);

        boolean existsByLineCode(String lineCode);

        /** @param plantId null이면 전체, {@code active} null이면 전체 */
        List<Line> findAll(Long plantId, Boolean active);
    }

    public interface Variants {
        Variant save(Variant variant);

        Optional<Variant> findById(Long id);

        boolean existsByVariantCode(String variantCode);

        /** @param itemId null이면 전체, {@code keyword} null이면 이름 조건 없음 */
        List<Variant> findAll(Long itemId, String keyword);
    }

    public interface Warehouses {
        Warehouse save(Warehouse warehouse);

        Optional<Warehouse> findById(Long id);

        boolean existsByWarehouseCode(String warehouseCode);

        /** @param plantId null이면 전체 */
        List<Warehouse> findAll(Long plantId);
    }

    public interface SalesChannels {
        SalesChannel save(SalesChannel channel);

        Optional<SalesChannel> findById(Long id);

        boolean existsByChannelCode(String channelCode);

        List<SalesChannel> findAll();
    }
}
