-- 桌面版初始数据：只保留默认出网白名单。
-- 账号概念已移除，不再写入本地管理员。

INSERT OR IGNORE INTO "egress_allowlist" ("id", "hosts")
VALUES (1, '["api.danbooru.donmai.us","cdn.donmai.us","safebooru.donmai.us","safebooru.org","yande.re","konachan.com","konachan.net","telegra.ph","cosplaytele.com","www.pixiv.net","i.pximg.net","agedm.io","www.agedm.io","jx.wuzhoupai.com","m3u8.girigirilove.com","jpg.girigirilove.com","ana.girigirilove.com","ani.girigirilove.com"]');
