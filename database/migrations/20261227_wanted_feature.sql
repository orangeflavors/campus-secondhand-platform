-- ============================================================================
-- 求购需求与卖家订单（一次性升级脚本）
--
-- 新库：直接执行 database/schema.sql，无需执行本文件。
-- 已有库：请先备份，再执行本脚本；不要重复执行 ALTER：
--   mysql -u root -p --default-character-set=utf8mb4 campus_secondhand < database/migrations/20261227_wanted_feature.sql
--
-- 说明：
-- 1. 新增求购需求与参考图片；求购需求独立于商品。
-- 2. 订单按来源区分商品/求购需求，新增待买家确认状态与卖家报价快照；
--    既有订单一律视为商品订单，数据和状态不变。
-- 3. 会话可以关联求购需求，原有商品会话视为 ITEM。
-- ============================================================================

SET NAMES utf8mb4;

CREATE TABLE wanted_post (
  id                   BIGINT        NOT NULL AUTO_INCREMENT,
  buyer_id             BIGINT        NOT NULL COMMENT '求购人（创建后不可更换）',
  title                VARCHAR(100)  NOT NULL,
  category_id          BIGINT        NOT NULL,
  acceptable_condition VARCHAR(20)   NOT NULL DEFAULT 'GOOD'
                       COMMENT '可接受成色：NEW / LIKE_NEW / GOOD / FAIR',
  description          TEXT          COMMENT '求购说明',
  budget_max           DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '预算上限，0 表示接受免费流转',
  handover_area        VARCHAR(50)   DEFAULT NULL COMMENT '期望的校内交付区域',
  status               VARCHAR(20)   NOT NULL DEFAULT 'DRAFT'
                       COMMENT 'DRAFT/PENDING/REJECTED/OPEN/IN_PROGRESS/FULFILLED/OFF_SHELF/VIOLATED',
  reject_reason        VARCHAR(500)  DEFAULT NULL COMMENT '审核驳回或违规下架原因',
  audit_by             BIGINT        DEFAULT NULL COMMENT '审核管理员',
  audit_at             DATETIME      DEFAULT NULL COMMENT '审核时间',
  listed_at            DATETIME      DEFAULT NULL COMMENT '公开时间，用于排序',
  created_at           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  version              INT           NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  KEY idx_wanted_status_listed (status, listed_at),
  KEY idx_wanted_category (category_id),
  KEY idx_wanted_buyer (buyer_id, status),
  CONSTRAINT fk_wanted_buyer FOREIGN KEY (buyer_id) REFERENCES sys_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '求购需求';

CREATE TABLE wanted_image (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  wanted_id   BIGINT       NOT NULL,
  url         VARCHAR(255) NOT NULL,
  sort_no     INT          NOT NULL DEFAULT 0,
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_wanted_image_wanted (wanted_id),
  CONSTRAINT fk_wanted_image_post FOREIGN KEY (wanted_id) REFERENCES wanted_post (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '求购参考图片';

ALTER TABLE trade_order
  MODIFY COLUMN item_id BIGINT DEFAULT NULL,
  ADD COLUMN source_type VARCHAR(20) NOT NULL DEFAULT 'ITEM' COMMENT 'ITEM / DEMAND' AFTER order_no,
  ADD COLUMN demand_id BIGINT DEFAULT NULL AFTER item_id,
  ADD COLUMN source_title VARCHAR(100) DEFAULT NULL COMMENT '提出订单时的发布标题快照' AFTER status,
  ADD COLUMN offer_price DECIMAL(10,2) DEFAULT NULL COMMENT '卖家对求购需求的报价' AFTER request_remark,
  ADD COLUMN offer_condition VARCHAR(20) DEFAULT NULL COMMENT '卖家提供的成色' AFTER offer_price,
  ADD COLUMN offer_description TEXT COMMENT '卖家供给说明' AFTER offer_condition,
  ADD COLUMN active_demand_key BIGINT GENERATED ALWAYS AS (
    CASE WHEN status IN ('DELIVERING','BUYER_CONFIRMED','SELLER_CONFIRMED','DISPUTE')
         THEN demand_id ELSE NULL END
  ) STORED COMMENT '求购需求活跃订单去重键' AFTER pending_buyer_key,
  ADD COLUMN pending_proposer_key VARCHAR(80) GENERATED ALWAYS AS (
    CASE WHEN status = 'PENDING_BUYER'
         THEN CONCAT(demand_id, '-', seller_id) ELSE NULL END
  ) STORED COMMENT '卖家待确认报价去重键' AFTER active_demand_key,
  ADD KEY idx_order_demand (demand_id),
  ADD UNIQUE KEY uk_order_active_demand (active_demand_key),
  ADD UNIQUE KEY uk_order_pending_proposer (pending_proposer_key),
  ADD CONSTRAINT fk_order_demand FOREIGN KEY (demand_id) REFERENCES wanted_post (id),
  ADD CONSTRAINT chk_order_source CHECK (
    (source_type = 'ITEM' AND item_id IS NOT NULL AND demand_id IS NULL)
    OR (source_type = 'DEMAND' AND item_id IS NULL AND demand_id IS NOT NULL)
  );

CREATE TABLE offer_image (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  order_id   BIGINT       NOT NULL,
  url        VARCHAR(255) NOT NULL,
  sort_no    INT          NOT NULL DEFAULT 0,
  created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_offer_image_order (order_id),
  CONSTRAINT fk_offer_image_order FOREIGN KEY (order_id) REFERENCES trade_order (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '卖家求购订单的实物图片';

ALTER TABLE conversation
  MODIFY COLUMN item_id BIGINT DEFAULT NULL,
  ADD COLUMN target_type VARCHAR(20) NOT NULL DEFAULT 'ITEM' COMMENT 'ITEM / DEMAND' AFTER id,
  ADD COLUMN demand_id BIGINT DEFAULT NULL AFTER item_id,
  ADD UNIQUE KEY uk_conversation_demand_seller (demand_id, seller_id),
  ADD CONSTRAINT fk_conversation_demand FOREIGN KEY (demand_id) REFERENCES wanted_post (id);
