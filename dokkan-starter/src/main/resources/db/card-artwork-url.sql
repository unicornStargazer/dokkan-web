-- Add the source artwork URL column to the existing card table.
-- This migration does not rebuild or rewrite the Elasticsearch index.
ALTER TABLE `card`
    ADD COLUMN `artwork_url` varchar(1024) DEFAULT NULL COMMENT 'KX Wiki card artwork URL';
