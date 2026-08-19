package com.madp.domain.master.domain.entity;

import com.madp.common.jpa.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 창고.
 *
 * <p>재고는 {@code (item, warehouse)} 복합키로 잡히므로 MRP의 현재고 집계가 이 마스터에
 * 의존한다. 8월에는 등록·조회만 있으면 된다.
 */
@Entity
@Table(name = "warehouse", schema = "master_db")
public class Warehouse extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "warehouse_id")
    private Long id;

    @Column(name = "warehouse_code", nullable = false, unique = true, length = 50)
    private String warehouseCode;

    @Column(name = "plant_id")
    private Long plantId;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    protected Warehouse() {
    }

    private Warehouse(String warehouseCode, Long plantId, String name) {
        this.warehouseCode = warehouseCode;
        this.plantId = plantId;
        this.name = name;
    }

    public static Warehouse create(String warehouseCode, Long plantId, String name) {
        MasterFields.requireText(warehouseCode, "warehouseCode");
        MasterFields.requireText(name, "name");
        return new Warehouse(warehouseCode.trim(), plantId, name.trim());
    }

    public void update(String name, Long plantId) {
        MasterFields.requireText(name, "name");
        this.name = name.trim();
        this.plantId = plantId;
    }

    public Long getId() {
        return id;
    }

    public String getWarehouseCode() {
        return warehouseCode;
    }

    public Long getPlantId() {
        return plantId;
    }

    public String getName() {
        return name;
    }
}
