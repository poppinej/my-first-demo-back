-- 城市与景点种子。内容为演示数据，待内容运营替换（正文为中文，name_en 首期留空）。
-- 固定小 ID 段（城市 1–9，景点 101–199）与本表的应用运行时雪花值不冲突；顺序即评分并列时的稳定排序依据。
INSERT INTO cities (id, slug, name, name_en, status)
VALUES (1, 'beijing', '北京', NULL, 'active'),
       (2, 'shanghai', '上海', NULL, 'active'),
       (3, 'chengdu', '成都', NULL, 'active'),
       (4, 'xian', '西安', NULL, 'active'),
       (5, 'hangzhou', '杭州', NULL, 'active');

INSERT INTO attractions (id, slug, name, name_en, summary, description, cover_image_url, city_id,
                         topic, rating, address, opening_hours, ticket_price, booking_url, status,
                         featured_rank)
VALUES (101, 'forbidden-city-palace', '故宫博物院', NULL,
        '世界现存规模最大的古代宫殿建筑群，明清两代皇宫。',
        '## 亮点
明清两代皇宫，世界现存规模最大的古代宫殿建筑群。

## 建议
预留半天到一天，按午门进、神武门出的顺序参观。',
        '/attractions/attraction-1.jpg', 1, 'history', 4.9,
        '北京市东城区景山前街4号', '08:30-17:00（周一闭馆）', '60 元（旺季）',
        'https://example.com/attractions/forbidden-city-palace', 'published', 0),
       (102, 'terracotta-warriors', '秦始皇兵马俑', NULL,
        '秦代陪葬坑，被誉为世界第八大奇迹。',
        '## 亮点
三个俑坑各具规模，一号坑最为震撼。

## 建议
旺季请提前预约，建议请讲解或租用语音导览。',
        '/attractions/attraction-4.jpg', 4, 'history', 4.9,
        '陕西省西安市临潼区秦陵北路', '08:30-18:00', '120 元',
        'https://example.com/attractions/terracotta-warriors', 'published', 0),
       (103, 'great-wall-mutianyu', '慕田峪长城', NULL,
        '保存完好的明代长城，敌楼密集、视野开阔。',
        '## 亮点
保存完好的明代长城段落，敌楼密集，游客相对较少。

## 建议
可以选择缆车上下，秋季红叶季最受欢迎。',
        '/attractions/attraction-2.jpg', 1, 'history', 4.8,
        '北京市怀柔区渤海镇慕田峪村', '07:30-18:00', '45 元',
        'https://example.com/attractions/great-wall-mutianyu', 'published', 0),
       (104, 'west-lake-hangzhou', '杭州西湖', NULL,
        '江南名湖，四季景色各异，苏堤白堤皆可漫步。',
        '## 亮点
四季景色各异，晴雨皆宜的江南名湖。

## 建议
沿苏堤、白堤步行或骑行环湖，傍晚在断桥看日落。',
        '/attractions/attraction-3.jpg', 5, 'nature', 4.8,
        '浙江省杭州市西湖区龙井路1号', '全天开放', '免费',
        'https://example.com/attractions/west-lake-hangzhou', 'published', 0),
       (105, 'bund-night-walk', '上海外滩', NULL,
        '黄浦江畔历史建筑群，夜晚灯光下的上海名片。',
        '## 亮点
黄浦江西岸的历史建筑群，与陆家嘴天际线隔江相望。

## 建议
夜晚灯光开启后景色最佳，适合城市漫步与摄影。',
        '/attractions/attraction-1.jpg', 2, 'city-walk', 4.7,
        '上海市黄浦区中山东一路', '全天开放', '免费',
        'https://example.com/attractions/bund-night-walk', 'published', 0),
       (106, 'chengdu-panda-base', '成都大熊猫繁育研究基地', NULL,
        '近距离观赏大熊猫的繁育研究基地。',
        '## 亮点
近距离观赏大熊猫与小熊猫的繁育研究基地。

## 建议
清晨入园看熊猫进食最活跃，建议预留半天。',
        '/attractions/attraction-2.jpg', 3, 'nature', 4.7,
        '四川省成都市成华区熊猫大道1375号', '07:30-18:00', '55 元',
        'https://example.com/attractions/chengdu-panda-base', 'published', 0),
       (107, 'huashan-peak', '华山', NULL,
        '五岳之一，以险峻著称，索道与栈道并存。',
        '## 亮点
五岳之一的险峻名山，长空栈道与鹞子翻身闻名。

## 建议
可选择西峰索道上山，预留一整天。',
        '/attractions/attraction-3.jpg', 4, 'nature', 4.6,
        '陕西省渭南市华阴市玉泉路南段', '07:00-19:00', '160 元',
        'https://example.com/attractions/huashan-peak', 'published', 0),
       (108, 'nanluoguxiang-hutong', '南锣鼓巷', NULL,
        '北京最完整的胡同街区之一，小店与四合院相连。',
        '## 亮点
北京最完整的胡同街区之一，两侧分布着四合院与小店。

## 建议
避开节假日高峰，从北口往南逛更顺路。',
        '/attractions/attraction-4.jpg', 1, 'city-walk', 4.5,
        '北京市东城区南锣鼓巷', '全天开放', '免费',
        'https://example.com/attractions/nanluoguxiang-hutong', 'published', 0),
       (109, 'chengdu-hotpot-street', '成都火锅一条街', NULL,
        '成都火锅店最密集的街区，麻辣鲜香一次尝遍。',
        '## 亮点
成都火锅店最密集的街区，麻辣鲜香一次尝遍。

## 建议
热门店需要排队，建议错峰或提前取号。',
        '/attractions/attraction-1.jpg', 3, 'food', 4.4,
        '四川省成都市锦江区春熙路商圈', '11:00-22:00', '人均 100 元',
        'https://example.com/attractions/chengdu-hotpot-street', 'published', 0),
       (110, 'shanghai-yuyuan', '上海豫园', NULL,
        '明代江南园林，与城隍庙商圈相连。',
        '## 亮点
明代江南园林与城隍庙商圈相连，可看园林也可尝小吃。

## 建议
园林与商圈可分半天游览，元宵灯会期间人气最高。',
        '/attractions/attraction-2.jpg', 2, 'history', 4.3,
        '上海市黄浦区福佑路168号', '09:00-16:30', '40 元',
        'https://example.com/attractions/shanghai-yuyuan', 'published', 0);
