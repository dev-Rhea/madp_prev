package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.Line;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Line Spring Data 인터페이스. 도메인은 이 타입을 모른다 —
 * {@code MasterRepositories.Lines}만 본다. {@link MasterRepositoryAdapters}가 잇는다.
 */
public interface LineJpaRepository extends JpaRepository<Line, Long> {
    boolean existsByLineCode(String lineCode);

    List<Line> findAllByOrderByIdAsc();

    List<Line> findAllByPlantIdOrderByIdAsc(Long plantId);

    List<Line> findAllByActiveOrderByIdAsc(boolean active);

    List<Line> findAllByPlantIdAndActiveOrderByIdAsc(Long plantId, boolean active);
}
