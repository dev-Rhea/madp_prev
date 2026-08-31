package com.madp.domain.production.infrastructure.persistence;

import com.madp.domain.production.domain.entity.ProductionOrder;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductionOrderJpaRepository extends JpaRepository<ProductionOrder, Long> {
}
