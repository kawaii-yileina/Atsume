-- 收藏分类：参考 Kazumi 的收藏状态，统一为想看 / 在看 / 看过。
-- 已有收藏没有状态，迁移后统一落在“想看”，不改变用户原来的收藏内容。
ALTER TABLE "favorite_item" ADD COLUMN "status" TEXT NOT NULL DEFAULT 'wish';

CREATE INDEX IF NOT EXISTS "idx_favorite_item_user_status"
    ON "favorite_item" ("user_id", "status");
