-- A13 admin editable outbound host allowlist
USE nexus_search;

CREATE TABLE IF NOT EXISTS `egress_allowlist`
(
    `id`          BIGINT      NOT NULL,
    `hosts`       LONGTEXT    NOT NULL COMMENT 'JSON array of hostnames',
    `update_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`)
) ENGINE = InnoDB COMMENT 'admin editable outbound host allowlist';

INSERT IGNORE INTO `egress_allowlist` (`id`, `hosts`)
VALUES (1, '["api.danbooru.donmai.us","cdn.donmai.us","safebooru.donmai.us","safebooru.org","yande.re","konachan.com","konachan.net","telegra.ph","cosplaytele.com","www.pixiv.net","i.pximg.net","agedm.io","www.agedm.io","jx.wuzhoupai.com","m3u8.girigirilove.com","jpg.girigirilove.com","ana.girigirilove.com","ani.girigirilove.com"]');
