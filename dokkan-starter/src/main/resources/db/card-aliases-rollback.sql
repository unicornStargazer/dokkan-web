-- Rollback for card-aliases.sql
ALTER TABLE `card`
    DROP COLUMN `aliases`;
