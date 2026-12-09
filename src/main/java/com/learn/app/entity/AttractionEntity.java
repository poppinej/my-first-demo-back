package com.learn.app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/**
 * 景点实体：首期内容与实用信息字段，供首页端点与后续列表 / 详情页消费。
 *
 * <p>{@code cityId} 指向 {@code cities.id}，按 database-convention 不建物理外键，只保留列与非空索引。
 *
 * <p>{@code rating} 用 {@link BigDecimal} 映射 {@code DECIMAL(2,1)}，与库表精度一致（{@code ddl-auto=validate}
 * 会校验）； {@code featuredRank} 为运营排序预留列，首期不参与查询（design D6）。
 */
@Entity
@Table(name = "attractions")
public class AttractionEntity extends BaseEntity {

    @Column(nullable = false, length = 64)
    private String slug;

    @Column(nullable = false, length = 128)
    private String name;

    @Column(name = "name_en", length = 256)
    private String nameEn;

    @Column(nullable = false, length = 512)
    private String summary;

    @Column(nullable = false, columnDefinition = "MEDIUMTEXT")
    private String description;

    @Column(name = "cover_image_url", nullable = false, length = 2048)
    private String coverImageUrl;

    @Column(name = "city_id", nullable = false)
    private long cityId;

    @Convert(converter = AttractionTopicConverter.class)
    @Column(nullable = false, length = 32)
    private AttractionTopic topic;

    @Column(nullable = false, precision = 2, scale = 1)
    private BigDecimal rating;

    @Column(nullable = false, length = 512)
    private String address;

    @Column(name = "opening_hours", nullable = false, length = 512)
    private String openingHours;

    @Column(name = "ticket_price", nullable = false, length = 128)
    private String ticketPrice;

    @Column(name = "booking_url", nullable = false, length = 2048)
    private String bookingUrl;

    @Convert(converter = AttractionStatusConverter.class)
    @Column(nullable = false, length = 16)
    private AttractionStatus status = AttractionStatus.DRAFT;

    @Column(name = "featured_rank", nullable = false)
    private int featuredRank;

    public AttractionEntity() {}

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getNameEn() {
        return nameEn;
    }

    public void setNameEn(String nameEn) {
        this.nameEn = nameEn;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getCoverImageUrl() {
        return coverImageUrl;
    }

    public void setCoverImageUrl(String coverImageUrl) {
        this.coverImageUrl = coverImageUrl;
    }

    public long getCityId() {
        return cityId;
    }

    public void setCityId(long cityId) {
        this.cityId = cityId;
    }

    public AttractionTopic getTopic() {
        return topic;
    }

    public void setTopic(AttractionTopic topic) {
        this.topic = topic;
    }

    public BigDecimal getRating() {
        return rating;
    }

    public void setRating(BigDecimal rating) {
        this.rating = rating;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getOpeningHours() {
        return openingHours;
    }

    public void setOpeningHours(String openingHours) {
        this.openingHours = openingHours;
    }

    public String getTicketPrice() {
        return ticketPrice;
    }

    public void setTicketPrice(String ticketPrice) {
        this.ticketPrice = ticketPrice;
    }

    public String getBookingUrl() {
        return bookingUrl;
    }

    public void setBookingUrl(String bookingUrl) {
        this.bookingUrl = bookingUrl;
    }

    public AttractionStatus getStatus() {
        return status;
    }

    public void setStatus(AttractionStatus status) {
        this.status = status;
    }

    public int getFeaturedRank() {
        return featuredRank;
    }

    public void setFeaturedRank(int featuredRank) {
        this.featuredRank = featuredRank;
    }
}
