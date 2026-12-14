-- Add the community aliases column to the existing card table.
-- Manual aliases are comma-separated and preserved across KX Wiki syncs.
ALTER TABLE `card`
    ADD COLUMN `aliases` varchar(512) DEFAULT NULL COMMENT '卡片社区外号/别名（逗号分隔，人工维护）' AFTER `card_name`;
