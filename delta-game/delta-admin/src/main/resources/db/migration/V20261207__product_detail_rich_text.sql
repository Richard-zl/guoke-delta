-- 商品详情富文本：description 保持纯文本简介，detail 存后台富文本编辑器产出的 HTML
ALTER TABLE `product`
    ADD COLUMN `detail` mediumtext DEFAULT NULL COMMENT '商品详情(富文本HTML，已做白名单清洗)' AFTER `description`;
