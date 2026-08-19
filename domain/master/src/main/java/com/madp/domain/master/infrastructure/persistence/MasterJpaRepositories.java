package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.Line;
import com.madp.domain.master.domain.entity.Plant;
import com.madp.domain.master.domain.entity.SalesChannel;
import com.madp.domain.master.domain.entity.Variant;
import com.madp.domain.master.domain.entity.Warehouse;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * 단순 마스터 5종의 Spring Data 인터페이스.
 *
 * <p>도메인은 이 타입들을 모른다 — {@code MasterRepositories}의 순수 인터페이스만 본다.
 * 어댑터가 두 쪽을 잇는다.
 */
public final class MasterJpaRepositories {

    private MasterJpaRepositories() {
    }

    public interface PlantJpa extends JpaRepository<Plant, Long> {
        boolean existsByPlantCode(String plantCode);

        List<Plant> findAllByActiveOrderByIdAsc(boolean active);

        List<Plant> findAllByOrderByIdAsc();
    }

    public interface LineJpa extends JpaRepository<Line, Long> {
        boolean existsByLineCode(String lineCode);

        List<Line> findAllByOrderByIdAsc();

        List<Line> findAllByPlantIdOrderByIdAsc(Long plantId);

        List<Line> findAllByActiveOrderByIdAsc(boolean active);

        List<Line> findAllByPlantIdAndActiveOrderByIdAsc(Long plantId, boolean active);
    }

    public interface VariantJpa extends JpaRepository<Variant, Long> {
        boolean existsByVariantCode(String variantCode);

        List<Variant> findAllByOrderByIdAsc();

        List<Variant> findAllByItemIdOrderByIdAsc(Long itemId);

        List<Variant> findAllByNameContainingIgnoreCaseOrderByIdAsc(String keyword);

        List<Variant> findAllByItemIdAndNameContainingIgnoreCaseOrderByIdAsc(
                Long itemId, String keyword);
    }

    public interface WarehouseJpa extends JpaRepository<Warehouse, Long> {
        boolean existsByWarehouseCode(String warehouseCode);

        List<Warehouse> findAllByOrderByIdAsc();

        List<Warehouse> findAllByPlantIdOrderByIdAsc(Long plantId);
    }

    public interface SalesChannelJpa extends JpaRepository<SalesChannel, Long> {
        boolean existsByChannelCode(String channelCode);

        List<SalesChannel> findAllByOrderByIdAsc();
    }
}
