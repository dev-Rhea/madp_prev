package com.madp.domain.master.domain.entity;

import com.madp.common.jpa.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 판매 채널.
 *
 * <p>수요계획의 UNIQUE 키가 {@code (salesChannelId, itemId, variantId, yearMonth)}이므로
 * 채널이 마스터로 존재해야 중복 판정(ERR_DM_001)이 성립한다.
 */
@Entity
@Table(name = "sales_channel", schema = "master_db")
public class SalesChannel extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "channel_id")
    private Long id;

    @Column(name = "channel_code", nullable = false, unique = true, length = 50)
    private String channelCode;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "region", length = 50)
    private String region;

    protected SalesChannel() {
    }

    private SalesChannel(String channelCode, String name, String region) {
        this.channelCode = channelCode;
        this.name = name;
        this.region = region;
    }

    public static SalesChannel create(String channelCode, String name, String region) {
        MasterFields.requireText(channelCode, "channelCode");
        MasterFields.requireText(name, "name");
        return new SalesChannel(channelCode.trim(), name.trim(), region);
    }

    public void update(String name, String region) {
        MasterFields.requireText(name, "name");
        this.name = name.trim();
        this.region = region;
    }

    public Long getId() {
        return id;
    }

    public String getChannelCode() {
        return channelCode;
    }

    public String getName() {
        return name;
    }

    public String getRegion() {
        return region;
    }
}
