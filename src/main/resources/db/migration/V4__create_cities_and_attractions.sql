-- 城市与景点表。slug 是业务唯一标识；景点的 city_id 指向 cities.id，
-- 按 database-convention 不建物理外键，只保留列与非空索引。
-- 种子数据（V5）使用固定小 ID 段（城市 1–9，景点 101–199），与应用运行时雪花值不冲突。
CREATE TABLE cities
(
    id         BIGINT      NOT NULL COMMENT '雪花主键，应用生成；种子使用固定小 ID 段',
    slug       VARCHAR(64) NOT NULL COMMENT 'kebab-case 唯一标识，与 Controller 校验同口径',
    name       VARCHAR(64) NOT NULL COMMENT '中文名，首期内容语言',
    name_en    VARCHAR(128) NULL COMMENT '英文名，预留列，首期可空',
    status     VARCHAR(16) NOT NULL COMMENT 'active / disabled；首期不参与查询',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted_at DATETIME(3) NULL COMMENT '软删除标记，业务读取需过滤',
    version    INT         NOT NULL DEFAULT 0 COMMENT '乐观锁版本，由 JPA 维护',
    PRIMARY KEY (id),
    UNIQUE KEY uq_cities_slug (slug),
    CONSTRAINT ck_cities_status CHECK (status IN ('active', 'disabled')),
    CONSTRAINT ck_cities_slug_kebab CHECK (slug REGEXP '^[a-z0-9]+(-[a-z0-9]+)*$')
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT '城市';

CREATE TABLE attractions
(
    id              BIGINT        NOT NULL COMMENT '雪花主键，应用生成；种子使用固定小 ID 段',
    slug            VARCHAR(64)   NOT NULL COMMENT 'kebab-case 唯一标识，后续列表/详情路由用',
    name            VARCHAR(128)  NOT NULL COMMENT '中文名，首期内容语言',
    name_en         VARCHAR(256)  NULL COMMENT '英文名，预留列，首期可空',
    summary         VARCHAR(512)  NOT NULL COMMENT '列表/卡片摘要',
    description     MEDIUMTEXT    NOT NULL COMMENT 'Markdown 正文',
    cover_image_url VARCHAR(2048) NOT NULL COMMENT '封面地址',
    city_id         BIGINT        NOT NULL COMMENT '所属城市 cities.id，无物理外键',
    topic           VARCHAR(32)   NOT NULL COMMENT 'history / nature / city-walk / food',
    rating          DECIMAL(2, 1) NOT NULL COMMENT '评分 0.0–5.0，首页按它降序',
    address         VARCHAR(512)  NOT NULL COMMENT '地址',
    opening_hours   VARCHAR(512)  NOT NULL COMMENT '开放时间',
    ticket_price    VARCHAR(128)  NOT NULL COMMENT '门票价格说明',
    booking_url     VARCHAR(2048) NOT NULL COMMENT '购票入口，摘要的 url 字段取它',
    status          VARCHAR(16)   NOT NULL COMMENT 'draft / published / archived',
    featured_rank   INT           NOT NULL DEFAULT 0 COMMENT '运营排序预留列，首期不参与查询',
    created_at      DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted_at      DATETIME(3)   NULL COMMENT '软删除标记，业务读取需过滤',
    version         INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本，由 JPA 维护',
    PRIMARY KEY (id),
    UNIQUE KEY uq_attractions_slug (slug),
    KEY idx_attractions_city_id (city_id),
    KEY idx_attractions_list (status, deleted_at, rating),
    CONSTRAINT ck_attractions_status CHECK (status IN ('draft', 'published', 'archived')),
    CONSTRAINT ck_attractions_topic CHECK (topic IN ('history', 'nature', 'city-walk', 'food')),
    CONSTRAINT ck_attractions_rating CHECK (rating BETWEEN 0 AND 5),
    CONSTRAINT ck_attractions_slug_kebab CHECK (slug REGEXP '^[a-z0-9]+(-[a-z0-9]+)*$')
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT '景点';
