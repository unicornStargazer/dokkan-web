-- Run only if the artwork URL field must be removed.
ALTER TABLE `card`
    DROP COLUMN `artwork_url`;
