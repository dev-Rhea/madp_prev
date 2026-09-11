package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.Plant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Plant Spring Data 인터페이스. 도메인은 이 타입을 모른다 —
 * {@code MasterRepositories.Plants}만 본다. {@link MasterRepositoryAdapters}가 잇는다.
 */
public interface PlantJpaRepository extends JpaRepository<Plant, Long> {
    boolean existsByPlantCode(String plantCode);

    List<Plant> findAllByActiveOrderByIdAsc(boolean active);

    List<Plant> findAllByOrderByIdAsc();
}
