package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.Warehouse;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Warehouse Spring Data 인터페이스. 도메인은 이 타입을 모른다 —
 * {@code MasterRepositories.Warehouses}만 본다. {@link MasterRepositoryAdapters}가 잇는다.
 */
public interface WarehouseJpaRepository extends JpaRepository<Warehouse, Long> {
    boolean existsByWarehouseCode(String warehouseCode);

    List<Warehouse> findAllByOrderByIdAsc();

    List<Warehouse> findAllByPlantIdOrderByIdAsc(Long plantId);
}
